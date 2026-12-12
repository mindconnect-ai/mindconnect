package ai.mindconnect.agent.api.rest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.OptionalLong;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * The JSON the REST API answers with, written by a mapper made as the host makes it ({@link HostJson}).
 * Pins the shapes clients read.
 */
class ApiJsonTest {

    private static final ObjectMapper JSON = HostJson.MAPPER;

    static JsonNode written(Object value) throws Exception {
        return JSON.readTree(JSON.writeValueAsString(value));
    }

    static JsonNode json(String text) throws Exception {
        return JSON.readTree(text.replace('\'', '"'));
    }

    @Test
    void a_message_of_the_history_is_written_as_it_always_was() throws Exception {
        TurnMessage said = new TurnMessage("m1", TurnId.of("t1"), TurnMessage.Type.USER,
                List.of(new ContentPart.Text("Hi"), new ContentPart.Document(
                        new ContentPart.MediaSource.FileId("f1"), "plan.pdf")), List.of(), Map.of());

        assertThat(written(new ManagedMessage("m1", 3, Instant.parse("2026-01-01T10:00:00Z"), said,
                OptionalLong.of(1200), OptionalInt.empty()))).isEqualTo(json("""
                {'id':'m1','sequence':3,'sentAt':'2026-01-01T10:00:00Z',
                 'message':{'id':'m1','turnId':'t1','type':'USER',
                   'content':[{'kind':'text','text':'Hi'},
                              {'kind':'document','source':{'kind':'file','fileId':'f1'},'name':'plan.pdf'}],
                   'toolCalls':[],'metadata':{}},
                 'durationMillis':1200,'tokens':null}"""));
    }

    @Test
    void a_path_is_the_plain_path() throws Exception {
        assertThat(JSON.writeValueAsString(Map.of("dir", Path.of("/srv/work")))).isEqualTo("{\"dir\":\"/srv/work\"}");
    }
}
