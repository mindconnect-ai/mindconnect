package ai.mindconnect.conversation.jackson;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.conversation.domain.ContentPart;
import ai.mindconnect.conversation.domain.ConversationId;
import ai.mindconnect.conversation.domain.Message;
import ai.mindconnect.conversation.domain.MessageId;
import ai.mindconnect.conversation.domain.ParticipantId;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Documents as the stores hold them today read back equal and are written in the very same shape. */
class StoredJsonTest {

    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");
    private static final Instant UPDATED = Instant.parse("2026-01-03T04:05:06.789Z");

    private final ObjectMapper json = runtimeMapper();

    /** The mapper a store of conversations writes with. */
    private static ObjectMapper runtimeMapper() {
        return new JsonMapperFactory(List.of(new ConversationJsonModule())).builder()
                .addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
    }

    @Test
    void a_message_with_each_kind_of_part_keeps_its_stored_form() throws IOException {
        assertStoredForm("message", new Message(MessageId.of("m-1"), ConversationId.of("c-1"), 7L,
                ParticipantId.of("p-1"), List.of(new ContentPart.Text("Look at these"),
                        new ContentPart.Image("file-1", "photo.png", "image/png", 2048L),
                        new ContentPart.File("file-2", "report.pdf", "application/pdf", 4096L)),
                CREATED, Map.of("channel", "web")));
    }

    /**
     * Reads the stored document, compares it with what it stands for, and writes it again: the
     * same text, so no field is renamed, added, lost or moved.
     */
    private void assertStoredForm(String name, Object expected) throws IOException {
        String stored;
        try (InputStream in = getClass().getResourceAsStream("/stored/" + name + ".json")) {
            stored = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
        Object read = json.readValue(stored, expected.getClass());
        assertThat(read).isEqualTo(expected);
        assertThat(json.writeValueAsString(read)).isEqualTo(stored);
    }
}
