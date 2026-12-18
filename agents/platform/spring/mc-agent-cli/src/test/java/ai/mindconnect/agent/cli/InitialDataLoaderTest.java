package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.scope.TenantScope;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The CLI's seeding against stores in memory, with the seeds the jars on its class path ship. */
class InitialDataLoaderTest {

    private static final String STORED_SECRET = "sk-stored-test-value-0815";

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule())
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final InMemoryLlmConfigRepository llmConfigs = new InMemoryLlmConfigRepository(TenantScope.fixed("test"));
    private final RepositoryAgentManagement agents =
            new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private final InMemorySkillRepository skills = new InMemorySkillRepository(ScopeSupplier.local());
    private final InitialDataLoader loader = new InitialDataLoader(llmConfigs, agents, skills, mapper);

    /** The overwrite questions asked, as {@code type name: diff}; every one answered no. */
    private final List<String> asked = new ArrayList<>();

    private void load() {
        loader.load((type, name, diff) -> {
            asked.add(type + " " + name + ":\n" + diff);
            return false;
        });
    }

    @Test
    void the_common_seeds_are_found_on_the_class_path_and_imported() {
        load();

        assertThat(agents.getAgents().stream().map(agent -> agent.definition().name()))
                .hasSize(17).contains("default-chat", "Poet");
        assertThat(llmConfigs.findAll()).extracting(LlmConfig::name)
                .hasSize(8).contains("claude-default", "agent-default");
        assertThat(skills.findByName("pull-request-review")).isPresent();
        assertThat(skills.findByName("pptx-builder")).isPresent();
        assertThat(asked).isEmpty();
    }

    @Test
    void no_seed_file_is_on_the_class_path_in_two_places() throws IOException {
        List<String> files = Arrays.stream(new PathMatchingResourcePatternResolver()
                        .getResources("classpath*:initial-data/**/*.*"))
                .map(InitialDataLoaderTest::relativePath)
                .toList();

        assertThat(files).hasSize(28).contains("agent-definitions/default-chat.json", "mcp-servers/gmail.json")
                .doesNotHaveDuplicates();
    }

    /** The part after {@code initial-data/}, the same for a file in a folder and in a jar. */
    private static String relativePath(Resource resource) {
        try {
            String url = resource.getURL().toString();
            return url.substring(url.lastIndexOf("initial-data/") + "initial-data/".length());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void a_second_load_imports_nothing_twice_and_asks_nothing() {
        load();
        load();

        assertThat(agents.getAgents()).hasSize(17);
        assertThat(llmConfigs.findAll()).hasSize(8);
        assertThat(asked).isEmpty();
    }

    @Test
    void a_changed_llm_config_is_shown_with_its_api_key_masked() {
        load();
        LlmConfig stored = llmConfigs.findByName("claude-default").orElseThrow();
        llmConfigs.save(stored.withApiKey(STORED_SECRET));

        load();

        assertThat(asked).hasSize(1);
        assertThat(asked.get(0)).startsWith("LLM config claude-default:").contains("apiKey")
                .doesNotContain(STORED_SECRET);
        assertThat(llmConfigs.findByName("claude-default").orElseThrow().apiKey())
                .as("answered no: the stored record stays").isEqualTo(STORED_SECRET);
    }

    @Test
    void a_changed_agent_is_shown_field_by_field_and_overwritten_when_confirmed() {
        load();
        ManagedAgent poet = agents.findAgentByName("Poet").orElseThrow();
        agents.update(poet.id(), poet.version(), stored -> new ManagedAgent(stored.id(), stored.definition(),
                stored.group(), Optional.of("changed-icon"), stored.welcomeMessage(), stored.status(),
                stored.createdAt(), stored.updatedAt(), stored.version()));

        List<String> diffs = new ArrayList<>();
        loader.load((type, name, diff) -> {
            diffs.add(diff);
            return true;
        });

        assertThat(diffs).containsExactly("  icon: changed-icon → feather\n");
        assertThat(agents.findAgentByName("Poet").orElseThrow().icon()).contains("feather");
        assertThat(agents.findAgentByName("Poet").orElseThrow().id()).isEqualTo(poet.id());
    }
}
