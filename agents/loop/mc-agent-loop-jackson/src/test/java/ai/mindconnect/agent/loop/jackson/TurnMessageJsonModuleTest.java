package ai.mindconnect.agent.loop.jackson;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class TurnMessageJsonModuleTest {

    private final ObjectMapper json = new JsonMapperFactory(List.of(new TurnMessageJsonModule())).create();

    private static final TurnMessage MESSAGE = new TurnMessage("m1", TurnId.of("t1"), TurnMessage.Type.USER,
            List.of(new ContentPart.Text("Look at this"),
                    new ContentPart.Image(new ContentPart.MediaSource.FileId("f1"), ContentPart.Image.Detail.AUTO,
                            "photo.png")),
            List.of(ToolCall.of("c1", "bash", Map.of("command", "ls"))), Map.of("durationMs", 12));

    @Test
    void a_message_is_written_as_a_session_file_keeps_it() throws Exception {
        assertThat(json.readTree(json.writeValueAsString(MESSAGE)))
                .isEqualTo(json.valueToTree(new TurnMessageConverter().toJson(MESSAGE)));
        assertThat(json.readTree(json.writeValueAsString(MESSAGE))).isEqualTo(json.readTree("{\"id\":\"m1\",\"turnId\":\"t1\",\"type\":\"USER\","
                + "\"content\":[{\"kind\":\"text\",\"text\":\"Look at this\"},{\"kind\":\"image\",\"source\":"
                + "{\"kind\":\"file\",\"fileId\":\"f1\"},\"detail\":\"AUTO\",\"name\":\"photo.png\"}],"
                + "\"toolCalls\":[{\"callId\":\"c1\",\"toolName\":\"bash\",\"arguments\":{\"command\":\"ls\"},"
                + "\"tool\":\"bash\"}],\"metadata\":{\"durationMs\":12}}"));
    }

    @Test
    void a_message_and_its_parts_read_back() throws Exception {
        assertThat(json.readValue(json.writeValueAsString(MESSAGE), TurnMessage.class)).isEqualTo(MESSAGE);
        String parts = json.writeValueAsString(MESSAGE.content());
        assertThat(json.readValue(parts, new TypeReference<List<ContentPart>>() { })).isEqualTo(MESSAGE.content());
    }

    @Test
    void a_part_alone_says_its_kind() throws Exception {
        assertThat(json.readTree(json.writeValueAsString(new ContentPart.Text("Hi"))))
                .isEqualTo(json.readTree("{\"kind\":\"text\",\"text\":\"Hi\"}"));
    }
}
