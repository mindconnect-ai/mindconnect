package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.KeyDeserializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.EnumFeature;
import com.fasterxml.jackson.databind.deser.BeanDeserializerModifier;
import com.fasterxml.jackson.databind.deser.std.EnumDeserializer;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;


/**
 * The JSON of the REST API: the host's, but every enum value is written in lower snake case
 * ({@code needs_approval}) and read in that spelling alone — an upper-case or unknown value is refused, naming
 * the values there are. Only what goes over HTTP is written so: the stores keep the host's mapper
 * and their converter, so what they hold — and every installation's data — stays as it is. Here beside the
 * controllers, which read and write with it, so that they need nothing of the auto-configuration that creates them.
 */
public final class WireJson {

    private WireJson() {
    }

    public static ObjectMapper of(ObjectMapper host) {
        if (host instanceof JsonMapper json) {
            return json.rebuild().enable(EnumFeature.WRITE_ENUMS_TO_LOWERCASE).addModule(spelling()).build();
        }
        return host.copy().configure(EnumFeature.WRITE_ENUMS_TO_LOWERCASE, true).registerModule(spelling());
    }

    /** The one spelling of an enum value on the wire: its name in lower case. */
    public static String wireName(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    /**
     * {@code value} as the wire spells a value of {@code type}.
     *
     * @throws IllegalArgumentException for another spelling, naming the values there are
     */
    public static <E extends Enum<E>> E wireValue(Class<E> type, String value) {
        for (E constant : type.getEnumConstants()) {
            if (wireName(constant).equals(value)) return constant;
        }
        throw new IllegalArgumentException("\"" + value + "\" is not one of " + accepted(type));
    }

    private static String accepted(Class<?> type) {
        return Arrays.stream(type.getEnumConstants()).map(constant -> wireName((Enum<?>) constant))
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private static SimpleModule spelling() {
        SimpleModule module = new SimpleModule("mindconnect-wire-spelling");
        module.setDeserializerModifier(new BeanDeserializerModifier() {
            @Override
            public JsonDeserializer<?> modifyEnumDeserializer(DeserializationConfig config, JavaType type,
                                                              BeanDescription description,
                                                              JsonDeserializer<?> deserializer) {
                // An enum that names its values itself (@JsonValue, @JsonCreator, @JsonProperty) keeps its names.
                return deserializer.getClass() == EnumDeserializer.class && namedByJava(config, description)
                        ? new LowerCaseEnum(type.getRawClass()) : deserializer;
            }

            @Override
            public KeyDeserializer modifyKeyDeserializer(DeserializationConfig config, JavaType type,
                                                         KeyDeserializer deserializer) {
                return type.isEnumType() && namedByJava(config, config.introspectClassAnnotations(type))
                        ? new LowerCaseEnumKey(type.getRawClass()) : deserializer;
            }
        });
        return module;
    }

    private static boolean namedByJava(DeserializationConfig config, BeanDescription description) {
        if (description.findJsonValueAccessor() != null) return false;
        Enum<?>[] constants = (Enum<?>[]) description.getBeanClass().getEnumConstants();
        String[] explicit = config.getAnnotationIntrospector().findEnumValues(config,
                description.getClassInfo(), constants, new String[constants.length]);
        return Arrays.stream(explicit).allMatch(name -> name == null);
    }

    /** An enum value in its wire spelling; any other is refused, naming the ones there are. */
    private static final class LowerCaseEnum extends StdDeserializer<Enum<?>> {

        LowerCaseEnum(Class<?> type) {
            super(type);
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Enum<?> deserialize(JsonParser in, DeserializationContext context) throws IOException {
            String text = in.getText();
            if (in.currentToken() == JsonToken.VALUE_STRING) {
                try {
                    return wireValue((Class) handledType(), text);
                } catch (IllegalArgumentException e) {
                    // refused below, as for a value that is no text
                }
            }
            throw context.weirdStringException(text, handledType(),
                    "not one of the values accepted: " + accepted(handledType()));
        }
    }

    private static final class LowerCaseEnumKey extends KeyDeserializer {

        private final Class<?> type;

        LowerCaseEnumKey(Class<?> type) {
            this.type = type;
        }

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Object deserializeKey(String key, DeserializationContext context) throws IOException {
            try {
                return wireValue((Class) type, key);
            } catch (IllegalArgumentException e) {
                return context.handleWeirdKey(type, key, "not one of the values accepted: " + accepted(type));
            }
        }
    }
}
