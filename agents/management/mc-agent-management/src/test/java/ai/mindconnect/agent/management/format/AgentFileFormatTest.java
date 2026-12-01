package ai.mindconnect.agent.management.format;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Agent files as installations have them: two seed files in the form written
 * before 1.0, and what the store holds of them. What a file says must stay
 * what it says — its ids above all, which are plain strings.
 *
 * <p>Compared as JSON, not as text: the entries of an agent's metadata are
 * written in an order that differs from one start of the JVM to the next.
 */
class AgentFileFormatTest {

    /** Its modules found as every mapper of the installation finds them: through the {@code ServiceLoader}. */
    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final AgentJson files = new AgentJson(json);

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void a_file_of_the_earlier_form_is_stored_as_it_always_was(String agent) throws Exception {
        String stored = files.write(files.read(resource(agent + ".earlier.json")));

        assertThat(json.readTree(stored)).isEqualTo(json.readTree(resource(agent + ".stored.json")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void a_stored_file_read_and_written_again_says_the_same(String agent) throws Exception {
        String stored = resource(agent + ".stored.json");

        assertThat(json.readTree(files.write(files.read(stored)))).isEqualTo(json.readTree(stored));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void the_ids_of_a_stored_file_are_plain_strings(String agent) throws Exception {
        JsonNode written = json.readTree(files.write(files.read(resource(agent + ".stored.json"))));

        assertThat(written.get("id").isTextual()).isTrue();
        assertThat(written.at("/definition/metadata/id").isTextual()).isTrue();
        assertThat(written.findValues("value")).as("no id wrapped in an object").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void sub_agents_and_skills_set_through_the_definition_are_stored_where_they_always_were(String agent)
            throws Exception {
        String stored = resource(agent + ".stored.json");
        ManagedAgent read = files.read(stored);
        AgentDefinition definition = read.definition();
        AgentDefinition again = definition.withSubAgents(definition.subAgents());
        again = definition.skills().map(again::withSkills).orElseGet(again::withEverySkill);

        assertThat(json.readTree(files.write(read.withDefinition(again)))).isEqualTo(json.readTree(stored));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void the_sub_agents_and_skills_of_a_stored_file_are_read_through_the_definition(String agent) throws Exception {
        JsonNode stored = json.readTree(resource(agent + ".stored.json")).at("/definition/metadata");
        AgentDefinition definition = files.read(resource(agent + ".stored.json")).definition();

        assertThat(definition.subAgents()).isEqualTo(names(stored.get("subAgents")));
        assertThat(definition.skills()).isEqualTo(stored.has("skills")
                ? Optional.of(names(stored.get("skills"))) : Optional.empty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"default-chat", "title-generator"})
    void the_tools_of_a_stored_file_taken_apart_by_their_readers_and_put_together_again_are_stored_as_they_were(
            String agent) throws Exception {
        String stored = resource(agent + ".stored.json");
        ManagedAgent read = files.read(stored);
        AgentDefinition definition = read.definition();
        // The way a client edits them: flat, through the readers, and back through the withers.
        List<ToolBinding> again = AgentToolJson.bindings(AgentToolJson.of(definition.tools()));

        assertThat(json.readTree(files.write(read.withDefinition(new AgentDefinition(definition.name(),
                definition.description(), definition.instructions(), definition.modelSettings(), again,
                definition.maxRounds(), definition.metadata())))))
                .isEqualTo(json.readTree(stored));
    }

    @Test
    void the_readers_of_a_stored_tool_read_what_the_file_says() throws Exception {
        List<ToolBinding> tools = files.read(resource("default-chat.stored.json")).definition().tools();
        ToolBinding bash = tools.stream().filter(tool -> tool.name().equals("bash")).findFirst().orElseThrow();
        ToolBinding fileList = tools.stream().filter(tool -> tool.name().equals("file_list")).findFirst().orElseThrow();
        ToolBinding outline = tools.stream().filter(tool -> tool.name().equals("document_outline")).findFirst()
                .orElseThrow();

        assertThat(ToolBindingId.ofOrRandom(bash)).isEqualTo(ToolBindingId.of("00000003-0000-0000-0000-000000000005"));
        assertThat(bash.needsApproval()).isTrue();
        assertThat(bash.description()).contains("Executes a bash command and returns the output.");
        assertThat(bash.maxResultChars()).isEmpty();
        assertThat(fileList.overrides()).containsEntry("baseDir", "");
        assertThat(fileList.needsApproval()).isFalse();
        assertThat(outline.deferred()).isTrue();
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

    @Test
    void a_tool_under_another_name_with_fixed_and_required_parameters_is_stored_as_its_overrides_always_were()
            throws Exception {
        String stored = """
                {"name": "search_contracts", "deferred": false, "metadata": {
                 "overrides": {"tool": "search_archive", "fixedParameters": {"collection": "contracts"},
                               "requiredParameters": ["query"]},
                 "description": "Searches the contracts.", "maxResultChars": 2000}}
                """;
        ToolBinding named = ToolBinding.of("search_contracts").forTool("search_archive")
                .withFixedParameter("collection", "contracts").withRequiredParameter("query")
                .withDescription("Searches the contracts.").withMaxResultChars(2000);

        assertThat(json.readTree(json.writeValueAsString(named))).isEqualTo(json.readTree(stored));
        ToolBinding read = json.readValue(stored, ToolBinding.class);
        assertThat(read).isEqualTo(named);
        assertThat(read.tool()).contains("search_archive");
        assertThat(read.fixedParameters()).containsExactly(java.util.Map.entry("collection", "contracts"));
        assertThat(read.requiredParameters()).containsExactly("query");
    }

    private static List<String> names(JsonNode list) {
        List<String> names = new ArrayList<>();
        list.forEach(name -> names.add(name.asText()));
        return names;
    }

    private static String resource(String name) {
        try (InputStream in = AgentFileFormatTest.class.getResourceAsStream("/agent-files/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
