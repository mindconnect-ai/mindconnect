package ai.mindconnect.agent.loop.jackson;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;

/**
 * A {@link TurnMessage} and a {@link ContentPart} in JSON as a session file keeps them
 * ({@link TurnMessageConverter}): every part says its {@code kind}, so a client reads a message of
 * an API with the same converter. For the mapper of a web layer; the stores write through the
 * converter themselves. A {@code ToolCall} is not covered: outside a message it is a plain record.
 */
public class TurnMessageJsonModule extends SimpleModule {

    private static final TurnMessageConverter MESSAGES = new TurnMessageConverter();
    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() { };

    public TurnMessageJsonModule() {
        super("mindconnect-turn-message");
        addSerializer(TurnMessage.class, new StdSerializer<>(TurnMessage.class) {
            @Override
            public void serialize(TurnMessage message, JsonGenerator out, SerializerProvider provider)
                    throws IOException {
                provider.defaultSerializeValue(MESSAGES.toJson(message), out);
            }
        });
        addSerializer(ContentPart.class, new StdSerializer<>(ContentPart.class) {
            @Override
            public void serialize(ContentPart part, JsonGenerator out, SerializerProvider provider)
                    throws IOException {
                provider.defaultSerializeValue(MESSAGES.contentToJson(List.of(part)).getFirst(), out);
            }
        });
        addDeserializer(TurnMessage.class, new StdDeserializer<>(TurnMessage.class) {
            @Override
            public TurnMessage deserialize(JsonParser in, DeserializationContext context) throws IOException {
                return MESSAGES.fromJson(in.readValueAs(JSON_OBJECT));
            }
        });
        addDeserializer(ContentPart.class, new StdDeserializer<>(ContentPart.class) {
            @Override
            public ContentPart deserialize(JsonParser in, DeserializationContext context) throws IOException {
                Map<String, Object> part = in.readValueAs(JSON_OBJECT);
                return MESSAGES.contentFromJson(List.of(part)).getFirst();
            }
        });
    }
}
