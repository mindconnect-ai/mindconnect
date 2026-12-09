package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A runtime given its models as configs: the LLM gateway's plugins over the configs, the one an agent
 * names — and the models closed once with the runtime.
 */
@Timeout(20)
class SessionRuntimeBuilderLlmConfigTest {

    private static final LlmConfig FAST = LlmConfig.builder().name("fast").provider(StandardLlmModelProvider.OPENAI)
            .model("gpt-5.4-mini").apiKey("key").build();
    private static final LlmConfig BIG = LlmConfig.builder().name("big").provider(StandardLlmModelProvider.ANTHROPIC)
            .model("claude-opus-4-8").apiKey("key").build();

    private final AtomicInteger closed = new AtomicInteger();
    /** Our models as the test speaks them: each answers with the model it was asked as. */
    private final LlmModelBundle models = new LlmModelBundle() {
        @Override
        public Map<LlmModelProviderId, LlmChatModel> chatModel() {
            LlmChatModel answering = (endpoint, request, handler, cancellation, listener) -> {
                handler.accept(new LlmChatStreamChunk.TextDelta("answered by " + request.model()));
                handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
            };
            return Map.of(StandardLlmModelProvider.OPENAI.providerId(), answering,
                    StandardLlmModelProvider.ANTHROPIC.providerId(), answering);
        }

        @Override
        public void close() {
            closed.incrementAndGet();
        }
    };

    @Test
    void each_agent_runs_on_the_config_it_names() {
        PluginRegistry registry = new DefaultPluginRegistry();
        // The program's own models, in place of ours.
        registry.provide(LlmModelBundle.class, () -> models);
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Helps.")
                .instructions("You help.")
                .model("fast")
                .build();
        AgentDefinition expert = AgentDefinition.builder()
                .name("expert")
                .description("Knows more.")
                .instructions("You know.")
                .model("big")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).model(FAST, BIG)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Session helped = runtime.sessionService().open(SessionSpec.of(assistant));
            Session advised = runtime.sessionService().open(SessionSpec.of(expert));

            assertThat(runtime.turnService().ask(helped.id(), "Hi?")).isEqualTo("answered by gpt-5.4-mini");
            assertThat(runtime.turnService().ask(advised.id(), "Hi?")).isEqualTo("answered by claude-opus-4-8");
        }

        assertThat(closed).hasValue(1);
    }
}
