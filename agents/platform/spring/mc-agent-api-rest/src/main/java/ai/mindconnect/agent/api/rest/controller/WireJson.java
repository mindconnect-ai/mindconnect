package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.KeyDeserializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.cfg.EnumFeature;
import com.fasterxml.jackson.databind.deser.BeanDeserializerModifier;
import com.fasterxml.jackson.databind.deser.std.EnumDeserializer;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;

import ai.mindconnect.agent.api.service.session.AnswerInterruptionRequest;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * The JSON of the REST API: the host's, but every enum value is written in lower snake case
 * ({@code needs_approval}) and read in that spelling alone — an upper-case or unknown value is refused, naming
 * the values there are. A message's {@code type} and an image part's {@code detail} are spelled so too, though the
 * session files keep them in upper case. A standard LLM provider ({@code openai}) likewise, while a stored config
 * names it {@code OPENAI}; a provider of the application's own ({@code scripted}) keeps its id. An interruption
 * carries its {@code id}, and an answer that holds for the session says {@code remember: "session"}, kept as
 * {@code true}. A body is read strictly: a key its record does not have is refused. Only what goes over HTTP is written so: the stores keep the host's mapper
 * and their converter, so what they hold — and every installation's data — stays as it is. Here beside the
 * controllers, which read and write with it, so that they need nothing of the auto-configuration that creates them.
 */
public final class WireJson {

    private static final TurnMessageConverter MESSAGES = new TurnMessageConverter();
    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() { };

    private WireJson() {
    }

    public static ObjectMapper of(ObjectMapper host) {
        if (host instanceof JsonMapper json) {
            return json.rebuild().enable(EnumFeature.WRITE_ENUMS_TO_LOWERCASE)
                    .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).addModule(spelling()).build();
        }
        return host.copy().configure(EnumFeature.WRITE_ENUMS_TO_LOWERCASE, true)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true).registerModule(spelling());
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
        module.addSerializer(LlmModelProvider.class, new StdSerializer<>(LlmModelProvider.class) {
            @Override
            public void serialize(LlmModelProvider named, JsonGenerator out, SerializerProvider provider)
                    throws IOException {
                out.writeString(named instanceof StandardLlmModelProvider standard ? wireName(standard) : named.id());
            }
        });
        module.addDeserializer(LlmModelProvider.class, new StdDeserializer<>(LlmModelProvider.class) {
            @Override
            public LlmModelProvider deserialize(JsonParser in, DeserializationContext context) throws IOException {
                String id = in.getValueAsString();
                for (StandardLlmModelProvider standard : StandardLlmModelProvider.values()) {
                    if (wireName(standard).equals(id)) return standard;
                    if (standard.name().equals(id)) {
                        throw context.weirdStringException(id, LlmModelProvider.class,
                                "a standard provider is named " + wireName(standard));
                    }
                }
                return LlmModelProvider.of(id);
            }
        });
        module.addSerializer(TurnMessage.class, new StdSerializer<>(TurnMessage.class) {
            @Override
            public void serialize(TurnMessage message, JsonGenerator out, SerializerProvider provider)
                    throws IOException {
                Map<String, Object> json = new LinkedHashMap<>(MESSAGES.toJson(message));
                json.put("type", wireName(message.type()));
                json.put("content", wireParts(message.content()));
                if (message.metadata().get("answer") instanceof Map<?, ?> answer) {
                    Map<String, Object> metadata = new LinkedHashMap<>(message.metadata());
                    metadata.put("answer", wireAnswer(answer));
                    json.put("metadata", metadata);
                }
                provider.defaultSerializeValue(json, out);
            }
        });
        module.addSerializer(InterruptionAnswer.class, new StdSerializer<>(InterruptionAnswer.class) {
            @Override
            public void serialize(InterruptionAnswer answer, JsonGenerator out, SerializerProvider provider)
                    throws IOException {
                Map<String, Object> json = new LinkedHashMap<>();
                json.put("interruptionId", answer.interruptionId());
                json.put("answer", wireAnswer(answer.answer()));
                provider.defaultSerializeValue(json, out);
            }
        });
        module.setMixInAnnotation(Interruption.class, InterruptionWithId.class);
        module.addSerializer(ContentPart.class, new StdSerializer<>(ContentPart.class) {
            @Override
            public void serialize(ContentPart part, JsonGenerator out, SerializerProvider provider)
                    throws IOException {
                provider.defaultSerializeValue(wireParts(List.of(part)).getFirst(), out);
            }
        });
        module.addDeserializer(TurnMessage.class, new StdDeserializer<>(TurnMessage.class) {
            @Override
            public TurnMessage deserialize(JsonParser in, DeserializationContext context) throws IOException {
                Map<String, Object> json = new LinkedHashMap<>(in.readValueAs(JSON_OBJECT));
                json.put("type", stored(TurnMessage.Type.class, json.get("type")));
                json.put("content", storedParts(json.get("content")));
                return MESSAGES.fromJson(json);
            }
        });
        module.addDeserializer(ContentPart.class, new StdDeserializer<>(ContentPart.class) {
            @Override
            public ContentPart deserialize(JsonParser in, DeserializationContext context) throws IOException {
                return MESSAGES.contentFromJson(storedParts(List.of(in.readValueAs(JSON_OBJECT)))).getFirst();
            }
        });
        return module;
    }

    /** An answer as the wire spells it: {@code remember: true} as {@code "session"}. */
    private static Map<Object, Object> wireAnswer(Map<?, ?> answer) {
        Map<Object, Object> wire = new LinkedHashMap<>(answer);
        if (Boolean.TRUE.equals(wire.get("remember"))) {
            wire.put("remember", wireName(AnswerInterruptionRequest.Remember.SESSION));
        }
        return wire;
    }

    /** An interruption with its {@link Interruption#id()}, which names it in an answer. */
    @JsonPropertyOrder({"id"})
    private abstract static class InterruptionWithId {
        @JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
        abstract String id();
    }

    private static boolean namedByJava(DeserializationConfig config, BeanDescription description) {
        if (description.findJsonValueAccessor() != null) return false;
        Enum<?>[] constants = (Enum<?>[]) description.getBeanClass().getEnumConstants();
        String[] explicit = config.getAnnotationIntrospector().findEnumValues(config,
                description.getClassInfo(), constants, new String[constants.length]);
        return Arrays.stream(explicit).allMatch(name -> name == null);
    }

    /** The parts as the wire spells them: an image's {@code detail} in lower case. */
    private static List<Map<String, Object>> wireParts(List<ContentPart> content) {
        return MESSAGES.contentToJson(content).stream().map(part -> {
            if (!(part.get("detail") instanceof String detail)) return part;
            Map<String, Object> wire = new LinkedHashMap<>(part);
            wire.put("detail", wireName(ContentPart.Image.Detail.valueOf(detail)));
            return wire;
        }).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> storedParts(Object content) {
        if (!(content instanceof List<?> parts)) return (List<Map<String, Object>>) content;
        return parts.stream().map(part -> {
            Map<String, Object> stored = new LinkedHashMap<>((Map<String, Object>) part);
            if (stored.containsKey("detail")) {
                stored.put("detail", stored(ContentPart.Image.Detail.class, stored.get("detail")));
            }
            return stored;
        }).toList();
    }

    private static <E extends Enum<E>> String stored(Class<E> type, Object value) {
        return wireValue(type, String.valueOf(value)).name();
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
