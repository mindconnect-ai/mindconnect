package ai.mindconnect.agent.admin;

import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.agent.management.initialdata.BundledSeedReader;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The app seeds what it ships itself and what it shares with the CLI
 * (mc-agent-seeds), and every seed file is on the class path once: a copy in
 * two jars would be read twice.
 */
class BundledSeedReaderOnTheClassPathTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule())
            .registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final BundledSeedReader seeds = new BundledSeedReader(mapper, BundledSeedReader.CLASSPATH, InitialDataPatternResolver::resolve,
            new JsonMapperFactory(List.of(new LlmJsonModule())));

    @Test
    void the_app_finds_its_own_seeds_and_the_common_ones() {
        assertThat(seeds.agents()).extracting(BundledSeedReader.Seed::name).contains("Summarizer", "default-chat", "Poet");
        assertThat(seeds.llmConfigs()).extracting(BundledSeedReader.Seed::name)
                .contains("embeddings", "speech-to-text", "claude-default", "agent-default");
        assertThat(seeds.skills()).extracting(BundledSeedReader.Seed::name)
                .contains("pull-request-review", "pptx-builder");
        assertThat(seeds.workflows()).extracting(BundledSeedReader.Seed::name).contains("word-to-markdown", "hello");
    }

    @Test
    void no_seed_is_found_twice() {
        assertThat(seeds.all()).extracting(BundledSeedReader.Seed::key).doesNotHaveDuplicates();
    }

    @Test
    void no_seed_file_is_on_the_class_path_in_two_places() throws IOException {
        List<String> files = Arrays.stream(new PathMatchingResourcePatternResolver()
                        .getResources("classpath*:initial-data/**/*.*"))
                .map(BundledSeedReaderOnTheClassPathTest::relativePath)
                .toList();

        assertThat(files).contains("agent-definitions/default-chat.json", "mcp-servers/gmail.json")
                .doesNotHaveDuplicates();
    }

    @Test
    void the_default_chat_prompt_names_none_of_its_callable_agents() throws IOException {
        Resource file = new PathMatchingResourcePatternResolver()
                .getResource("classpath:initial-data/agent-definitions/default-chat.json");
        JsonNode agent = mapper.readTree(file.getInputStream()).path("definition");
        String prompt = agent.path("instructions").asText();

        assertThat(agent.path("metadata").path("subAgents")).isNotEmpty();
        agent.path("metadata").path("subAgents").forEach(name -> assertThat(prompt).doesNotContain(name.asText()));
    }

    @Test
    void every_shipped_agent_file_is_written_in_the_documented_form() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:initial-data/agent-definitions/*.json");

        assertThat(files).isNotEmpty();
        for (Resource file : files) {
            JsonNode agent = mapper.readTree(file.getInputStream());
            assertThat(agent.has("definition")).as(file.getFilename()).isTrue();
            assertThat(agent.path("status").asText()).as(file.getFilename()).isEqualTo("active");
        }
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
}
