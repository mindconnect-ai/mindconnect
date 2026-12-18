package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;

/**
 * What {@link KnowledgeDemo} claims, with a model the test speaks for and an embedder without network: the
 * handbook goes into the store in chunks of whole paragraphs, the agent is offered {@code vector_search}, and the
 * search it calls returns the paragraph that answers the question. Where the runtime has an embedding
 * model nobody hears that the knowledge tools are missing; where it has none, the agent that names one
 * hears it once.
 */
@Timeout(60)
class KnowledgeDemoTest {

    /** Texts about holidays point one way, everything else another: the holiday paragraphs rank first. */
    private static final LlmEmbeddingGateway EMBEDDINGS = request -> request.texts().stream()
            .map(text -> text.toLowerCase().contains("holiday") ? new float[]{1f, 0f} : new float[]{0f, 1f})
            .toList();

    @TempDir
    Path data;

    /** What slf4j-simple writes, to System.err as it stands when it writes. */
    private final ByteArrayOutputStream log = new ByteArrayOutputStream();
    private PrintStream before;

    @BeforeEach
    void listen() {
        before = System.err;
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void stopListening() {
        System.setErr(before);
    }

    @Test
    void the_agent_answers_from_the_paragraph_its_search_finds() {
        ScriptedModel helpdesk = new ScriptedModel()
                .callTool("vector_search", Map.of("store", KnowledgeDemo.STORE, "query", "booking a holiday"))
                .answer("Book it in the HR portal at least 14 days before.");
        ScriptedModel model = new ScriptedModel().forAgent(KnowledgeDemo.HELPDESK.instructions(), helpdesk);
        Plugin embeddings = Plugin.of("embeddings", registry -> {
            registry.provide(LlmEmbeddingGateway.class, () -> EMBEDDINGS);
            registry.provide(LlmConfigRepository.class, () -> InMemoryLlmConfigRepository.of(
                    LlmConfig.of("embeddings", StandardLlmModelProvider.OPENAI, "text-embedding-3-small")
                            .withType(LlmConfigType.EMBEDDING)));
        });

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .plugin(embeddings).build()) {
            assertThat(KnowledgeDemo.index(runtime)).isEqualTo(4);
            assertThat(KnowledgeDemo.run(runtime)).contains("14 days");
        }
        assertThat(warnings()).as("the knowledge tools are bound, nobody says they are missing")
                .noneMatch(line -> line.contains("vector") || line.contains("Vector") || line.contains("Embedding"));

        assertThat(helpdesk.requests().getFirst().toolNames()).contains("vector_search");
        List<String> results = helpdesk.requests().getLast().messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).map(TurnMessage::text).toList();
        assertThat(results).hasSize(1);
        assertThat(results.getFirst()).contains("at least 14 days").contains("handbook.md");
        assertThat(results.getFirst().indexOf("14 days")).isLessThan(results.getFirst().indexOf("Travel costs"));
    }

    @Test
    void without_an_embedding_model_the_agent_that_names_the_knowledge_tool_hears_it_once() {
        ScriptedModel helpdesk = new ScriptedModel().answer("I cannot search the handbook.");
        ScriptedModel model = new ScriptedModel().forAgent(KnowledgeDemo.HELPDESK.instructions(), helpdesk);

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            assertThat(warnings()).as("at start nobody has named a knowledge tool yet")
                    .noneMatch(line -> line.contains("vector") || line.contains("Vector"));
            KnowledgeDemo.run(runtime);
        }

        assertThat(helpdesk.requests().getFirst().toolNames()).doesNotContain("vector_search");
        assertThat(warnings()).filteredOn(line -> line.contains("vector")).singleElement().asString()
                .contains("vector_search").contains("LlmEmbeddingGateway");
    }

    private List<String> warnings() {
        return log.toString(StandardCharsets.UTF_8).lines().filter(line -> line.contains(" WARN ")).toList();
    }
}
