package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;

/**
 * What {@link KnowledgeDemo} claims, with a model the test speaks for and an embedder without network: the
 * handbook goes into the store paragraph by paragraph, the agent is offered {@code vector_search}, and the
 * search it calls returns the paragraph that answers the question.
 */
@Timeout(60)
class KnowledgeDemoTest {

    /** Texts about holidays point one way, everything else another: the holiday paragraphs rank first. */
    private static final LlmEmbeddingGateway EMBEDDINGS = (config, texts) -> texts.stream()
            .map(text -> text.toLowerCase().contains("holiday") ? new float[]{1f, 0f} : new float[]{0f, 1f})
            .toList();

    @TempDir
    Path data;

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

        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .plugin(embeddings).build()) {
            assertThat(KnowledgeDemo.index(runtime)).isEqualTo(5);
            assertThat(KnowledgeDemo.run(runtime)).contains("14 days");
        }

        assertThat(helpdesk.requests().getFirst().toolNames()).contains("vector_search");
        List<String> results = helpdesk.requests().getLast().messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).map(TurnMessage::text).toList();
        assertThat(results).hasSize(1);
        assertThat(results.getFirst()).contains("at least 14 days").contains("handbook.md");
        assertThat(results.getFirst().indexOf("14 days")).isLessThan(results.getFirst().indexOf("Travel costs"));
    }
}
