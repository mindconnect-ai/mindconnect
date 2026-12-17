package ai.mindconnect.agent.management.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * An agent file is the managed agent as it is stored; a file of the form
 * the earlier runtime wrote is read into the same.
 */
class AgentJsonTest {

    private final AgentJson files = new AgentJson(new JsonMapperFactory(List.of(new IdJsonModule())).create().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));

    @Test
    void whatIsWrittenIsReadBackTheSame() {
        ManagedAgent owl = new ManagedAgent(AgentId.of("a1"),
                AgentDefinition.of("owl", "small")
                        .withDescription("Knows owls.")
                        .withInstructions("You know owls.")
                        .withToolBindings(List.of(new ToolBinding("bash", true, Map.of("needsApproval", true))))
                        .withMaxRounds(7)
                        .withMetadata("subAgents", List.of("mouse")),
                Optional.of("birds"), Optional.of("feather"), Optional.of("Hoot."), ManagedAgent.Status.DRAFT,
                Optional.of(Instant.parse("2026-01-01T00:00:00Z")), Optional.of(Instant.parse("2026-02-01T00:00:00Z")),
                3);

        assertThat(files.read(files.write(owl))).isEqualTo(owl);
        assertThat(files.write(owl)).contains("\"group\" : \"birds\"", "\"welcomeMessage\" : \"Hoot.\"",
                "\"createdAt\" : \"2026-01-01T00:00:00Z\"");
    }

    @Test
    void what_an_agent_does_not_say_is_written_as_null_and_read_as_empty_also_when_it_is_missing() {
        ManagedAgent plain = new ManagedAgent(AgentId.of("a1"),
                AgentDefinition.of("plain", "any").withMaxRounds(5),
                Optional.empty(), Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE,
                Optional.empty(), Optional.empty(), 1);

        String written = files.write(plain);

        assertThat(written).contains("\"group\" : null", "\"icon\" : null", "\"welcomeMessage\" : null",
                "\"createdAt\" : null", "\"updatedAt\" : null");
        assertThat(files.read(written)).isEqualTo(plain);
        assertThat(files.read(written.replace("\"group\" : null,", "").replace("\"createdAt\" : null,", "")))
                .isEqualTo(plain);
    }

    @Test
    void anIdIsItsPlainValue_andTheWrappedOneOfAnOlderStoreIsStillRead() {
        ManagedAgent owl = ManagedAgent.of(AgentDefinition.of("owl", "any").withMaxRounds(5));
        String written = files.write(new ManagedAgent(AgentId.of("a1"), owl.definition(), Optional.empty(),
                Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 1));

        assertThat(written).contains("\"id\" : \"a1\"");
        assertThat(files.read(written.replace("\"id\" : \"a1\"", "\"id\" : {\"value\" : \"a1\"}")).id())
                .isEqualTo(AgentId.of("a1"));
    }

    @Test
    void anAgentOfTheEarlierFormIsReadIntoTheSameShape() {
        ManagedAgent read = files.read("""
                {"id": "a1", "name": "owl", "description": "Knows owls.", "group": "birds", "icon": "feather",
                 "systemPrompt": "You know owls.", "welcomeMessage": "Hoot.", "llmConfigName": "small",
                 "maxIterations": 7, "status": "DEPRECATED",
                 "memoryConfig": {"kind": "auto_compact", "compactAtRatio": 0.8, "summaryPlacement": "USER_MESSAGE"},
                 "responseReviewers": ["checker"], "callableAgents": ["mouse"],
                 "skills": {"mode": "SPECIFIC", "names": ["hooting"]},
                 "tools": [
                   {"id": "t1", "name": "bash", "description": "Runs.", "enabled": true, "deferred": true,
                    "needsApproval": true, "maxResultChars": 100, "overrides": {"timeout": 5}},
                   {"id": "t2", "name": "web_search", "enabled": false}],
                 "createdAt": "2025-01-01T00:00:00Z", "updatedAt": "2025-01-02T00:00:00Z", "version": 4}
                """);

        assertThat(read.id()).isEqualTo(AgentId.of("a1"));
        assertThat(read.group()).contains("birds");
        assertThat(read.icon()).contains("feather");
        assertThat(read.welcomeMessage()).contains("Hoot.");
        assertThat(read.status()).isEqualTo(ManagedAgent.Status.DEPRECATED);
        assertThat(read.createdAt()).contains(Instant.parse("2025-01-01T00:00:00Z"));
        assertThat(read.version()).isEqualTo(4);
        AgentDefinition definition = read.definition();
        assertThat(definition.name()).isEqualTo("owl");
        assertThat(definition.instructions()).isEqualTo("You know owls.");
        assertThat(definition.modelSettings().model()).isEqualTo("small");
        assertThat(definition.maxRounds()).isEqualTo(7);
        assertThat(definition.tools()).as("a tool switched off is left out").extracting(ToolBinding::name)
                .containsExactly("bash");
        ToolBinding bash = definition.tools().get(0);
        assertThat(bash.deferred()).isTrue();
        assertThat(bash.metadata()).containsEntry(ToolBindingId.METADATA_KEY, "t1")
                .containsEntry(ToolBinding.DESCRIPTION, "Runs.")
                .containsEntry(ToolBinding.MAX_RESULT_CHARS, 100)
                .containsEntry(ToolBinding.OVERRIDES, Map.of("timeout", 5))
                .containsEntry("needsApproval", true);
        assertThat(definition.metadata()).containsEntry(AgentDefinition.AGENT_ID, "a1")
                .containsEntry("subAgents", List.of("mouse"))
                .containsEntry("reviewers", List.of("checker"))
                .containsEntry("skills", List.of("hooting"))
                .containsEntry("memory", Map.of("strategy", "compact", "maxConversationRatio", 0.8,
                        "summaryPlacement", "user_message"));
    }

    @Test
    void anEarlierAgentThatEvictedToolResultsPrunesThemAfterTheTurn() {
        ManagedAgent read = files.read("""
                {"name": "reader", "llmConfigName": "any", "memoryConfig": {"kind": "auto_compact",
                 "toolResultEviction": {"afterTurns": 1, "aboveTokens": 500}}}""");

        assertThat(read.definition().metadata().get("memory")).isEqualTo(
                java.util.Map.of("strategy", "compact", "toolResultPruning", "after_turn"));
    }

    @Test
    void anEarlierAgentOtherAgentsMayNotCallStaysSo() {
        ManagedAgent read = files.read("{\"name\": \"titles\", \"llmConfigName\": \"any\", \"callableByAgents\": false}");

        assertThat(read.definition().metadata()).containsEntry("callable", false);
        assertThat(files.read(files.write(read)).definition().metadata()).containsEntry("callable", false);
    }

    @Test
    void anEarlierAgentThatSaysLittleGetsTheDefaults() {
        ManagedAgent read = files.read("{\"name\": \"plain\", \"llmConfigName\": \"any\"}");

        assertThat(read.id().value()).isNotBlank();
        assertThat(read.status()).isEqualTo(ManagedAgent.Status.ACTIVE);
        assertThat(read.definition().maxRounds()).isEqualTo(10);
        assertThat(read.definition().modelSettings()).isEqualTo(ModelSettings.of("any"));
        assertThat(read.definition().metadata()).as("every skill, no memory setting")
                .doesNotContainKeys("skills", "memory", "reviewers");
    }

    @Test
    void the_enum_values_of_an_earlier_file_are_read_in_any_case_lower_case_as_documented() {
        ManagedAgent read = files.read("""
                {"name": "owl", "llmConfigName": "any", "status": "draft",
                 "skills": {"mode": "specific", "names": ["hooting"]},
                 "memoryConfig": {"kind": "AUTO_COMPACT", "summaryPlacement": "user_message"}}""");

        assertThat(read.status()).isEqualTo(ManagedAgent.Status.DRAFT);
        assertThat(read.definition().metadata()).containsEntry("skills", List.of("hooting"))
                .containsEntry("memory", Map.of("strategy", "compact", "summaryPlacement", "user_message"));
        assertThat(files.read("{\"name\": \"owl\", \"llmConfigName\": \"any\", \"skills\": {\"mode\": \"None\"}}")
                .definition().metadata()).containsEntry("skills", List.of());
    }

    @Test
    void an_enum_value_that_is_none_is_refused_naming_the_ones_there_are() {
        assertThatThrownBy(() -> files.read("""
                {"name": "owl", "llmConfigName": "any", "skills": {"mode": "some", "names": ["hooting"]}}"""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'some' is no skills mode")
                .hasMessageContaining("all, none, specific");
        assertThatThrownBy(() -> files.read("{\"name\": \"owl\", \"llmConfigName\": \"any\", \"status\": \"live\"}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("draft, active, deprecated");
        assertThatThrownBy(() -> files.read("""
                {"name": "owl", "llmConfigName": "any", "memoryConfig": {"kind": "rolling"}}"""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("auto_compact");
        assertThatThrownBy(() -> files.read("""
                {"name": "owl", "llmConfigName": "any", "memoryConfig": {"kind": "auto_compact", "summaryPlacement": "top"}}"""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("user_message, system_prompt");
        assertThatThrownBy(() -> files.read("""
                {"definition": {"name": "owl", "modelSettings": {"model": "any"}, "maxRounds": 5,
                 "metadata": {"memory": {"strategy": "rolling"}}}, "status": "active"}"""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("compact");
        assertThatThrownBy(() -> files.read("""
                {"definition": {"name": "owl", "modelSettings": {"model": "any"}, "maxRounds": 5}, "status": "live"}"""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("draft, active, deprecated");
    }

    @Test
    void a_file_in_the_stored_form_is_read_with_lower_case_enums_and_without_what_the_store_adds() {
        ManagedAgent read = files.read("""
                {"id": "a1",
                 "definition": {"name": "owl", "description": "Knows owls.", "instructions": "You know owls.",
                   "modelSettings": {"model": "agent-default"}, "maxRounds": 7, "source": "managed",
                   "tools": [{"name": "file_read", "metadata": {"toolBindingId": "t1", "needsApproval": true}}],
                   "metadata": {"subAgents": ["mouse"], "skills": ["hooting"],
                                "memory": {"strategy": "compact", "summaryPlacement": "user_message"}}},
                 "group": "birds", "status": "active"}""");

        assertThat(read.status()).isEqualTo(ManagedAgent.Status.ACTIVE);
        assertThat(read.definition().instructions()).isEqualTo("You know owls.");
        assertThat(read.definition().subAgents()).containsExactly("mouse");
        assertThat(read.definition().tools().getFirst().name()).isEqualTo("file_read");
        assertThat(files.read(files.write(read))).as("what the store writes reads back the same").isEqualTo(read);
    }

    @Test
    void a_file_in_the_stored_form_that_says_little_gets_the_defaults() {
        ManagedAgent read = files.read("""
                {"definition": {"name": "plain", "modelSettings": {"model": "any"}}}""");

        assertThat(read.status()).isEqualTo(ManagedAgent.Status.ACTIVE);
        assertThat(read.definition().maxRounds()).isEqualTo(10);
        assertThat(read.definition().tools()).isEmpty();
        assertThat(read.definition().modelSettings()).isEqualTo(ModelSettings.of("any"));
    }

    @Test
    void textThatIsNoAgentIsRefused() {
        assertThatThrownBy(() -> files.read("[]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> files.read("{\"description\": \"nameless\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> files.read("not json")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> files.read("{\"name\": \"plain\"}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("names no model");
    }
}
