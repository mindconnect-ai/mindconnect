package ai.mindconnect.agentrest.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.format.AgentJson;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The flat tool entries a client edits carry a stored tool binding there and back unchanged. */
class AgentToolJsonTest {

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final AgentJson files = new AgentJson(json);

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void the_tools_of_a_stored_file_taken_apart_by_their_readers_and_put_together_again_are_stored_as_they_were(
            String agent) throws Exception {
        String stored = resource(agent + ".stored.json");
        ManagedAgent read = files.read(stored);
        AgentDefinition definition = read.definition();
        // The way a client edits them: flat, through the readers, and back through the withers.
        List<ToolBinding> again = AgentToolJson.bindings(AgentToolJson.of(definition.tools()));

        assertThat(json.readTree(files.write(read.withDefinition(AgentDefinition.builder()
                .name(definition.name())
                .description(definition.description())
                .instructions(definition.instructions())
                .modelSettings(definition.modelSettings())
                .toolBindings(again)
                .maxRounds(definition.maxRounds())
                .metadata(definition.metadata())
                .build()))))
                .isEqualTo(json.readTree(stored));
    }

    @Test
    void a_stored_tool_with_a_result_limit_is_stored_as_it_was_after_its_readers_took_it_apart() throws Exception {
        String stored = """
                {"name": "web_read", "deferred": false, "metadata": {"toolBindingId": "t7",
                 "overrides": {"fixedParameters": {"site": "example.org"}}, "description": "Reads one page.",
                 "maxResultChars": 4000, "needsApproval": true}}
                """;
        ToolBinding read = json.readValue(stored, ToolBinding.class);

        assertThat(read.maxResultChars()).hasValue(4000);
        assertThat(json.readTree(json.writeValueAsString(AgentToolJson.of(read).toBinding())))
                .isEqualTo(json.readTree(stored));
    }

    private static String resource(String name) {
        try (InputStream in = AgentToolJsonTest.class.getResourceAsStream("/agent-files/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
