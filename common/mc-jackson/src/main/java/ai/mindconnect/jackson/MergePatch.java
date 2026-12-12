package ai.mindconnect.jackson;

import ai.mindconnect.common.DomainException;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * A JSON Merge Patch (RFC 7386) laid over a value of an API, in the shape the value has as JSON: a member the
 * patch names is set, {@code null} removes it, the others stay, at every depth; an array is replaced whole. The
 * result is read back as the value's type, so what that type refuses is refused: a member it does not know (a
 * typo does not vanish), a value of the wrong type. A refusal is {@link DomainException} INVALID.
 *
 * <p>The same reading takes a value whole ({@link #read}): a list or a map left out is empty, a number or a
 * flag left out is 0 or {@code false}, an optional value left out is empty.
 */
public final class MergePatch {

    private final ObjectMapper json;

    /** @param json the host's mapper, whose modules write and read the values as the API shows them */
    public MergePatch(ObjectMapper json) {
        this.json = json.copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        // A list or a map left out, or removed by a patch, is an empty one.
        for (Class<?> type : List.of(List.class, Set.class, Collection.class, Map.class)) {
            this.json.configOverride(type).setSetterInfo(JsonSetter.Value.forValueNulls(Nulls.AS_EMPTY));
        }
    }

    /** {@code patch} laid over {@code stored}. */
    public <T> T apply(T stored, JsonNode patch, Class<T> type) {
        return read(merged(json.valueToTree(stored), patch), type);
    }

    /** The change {@code patch} makes, for a service that changes a value with a function. */
    public <T> UnaryOperator<T> of(JsonNode patch, Class<T> type) {
        return stored -> apply(stored, patch, type);
    }

    /** {@code body} as a whole value of {@code type}. */
    public <T> T read(JsonNode body, Class<T> type) {
        if (body == null || !body.isObject()) {
            throw DomainException.invalid("Expected a JSON object for " + type.getSimpleName());
        }
        try {
            return json.treeToValue(body, type);
        } catch (UnrecognizedPropertyException e) {
            throw DomainException.invalid(type.getSimpleName() + " has no field '" + path(e) + "'");
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw DomainException.invalid("Not a valid " + type.getSimpleName() + ": " + reason(e));
        }
    }

    /** The optimistic lock of a patch: the {@code version} it was made from, {@code null} when it names none. */
    public static Long version(JsonNode patch) {
        JsonNode version = patch == null ? null : patch.get("version");
        if (version == null || version.isNull()) return null;
        if (!version.canConvertToLong() || !version.isIntegralNumber()) {
            throw DomainException.invalid("version is a number");
        }
        return version.asLong();
    }

    /** RFC 7386: {@code patch} over {@code target}; neither is changed. */
    public static JsonNode merged(JsonNode target, JsonNode patch) {
        if (patch == null || !patch.isObject()) {
            return patch;
        }
        ObjectNode result = target != null && target.isObject() ? ((ObjectNode) target).deepCopy()
                : JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> fields = patch.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (field.getValue().isNull()) {
                result.remove(field.getKey());
            } else {
                result.set(field.getKey(), merged(result.get(field.getKey()), field.getValue()));
            }
        }
        return result;
    }

    /** Where in the value: {@code definition.tools[0].nmae}. */
    private static String path(JsonMappingException e) {
        StringBuilder path = new StringBuilder();
        for (JsonMappingException.Reference step : e.getPath()) {
            if (step.getFieldName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(step.getFieldName());
            } else if (step.getIndex() >= 0) {
                path.append('[').append(step.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    /** What the type said, rather than where Jackson was. */
    private static String reason(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        return cause == e && e instanceof JsonProcessingException processing
                ? processing.getOriginalMessage() : message;
    }
}
