package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;

/**
 * A program with the builder and {@code mc-agent-loop-llm} but without {@code mc-llm-builder}, an
 * optional dependency: the surefire execution {@code without-mc-llm-builder} of this module runs
 * this test alone with that module left off the class path.
 */
class AgentLoopWithoutLlmBuilderTest {

    @Test
    void a_loop_on_a_chat_gateway_is_built_and_answers_without_the_llm_builder_module() throws Exception {
        assertNotOnClassPath();
        LlmChatGateway chatGateway = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("answered on " + request.configName()));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };

        try (AgentLoop loop = new AgentLoopBuilder().chatGateway(chatGateway).defaultModel("fast")
                .instructions("Greet.").build()) {
            assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("answered on fast");
        }
    }

    @Test
    void a_model_from_a_config_says_the_llm_builder_module_is_missing() {
        assertNotOnClassPath();
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model("gpt-test")
                .apiKey("key").build();

        assertThatThrownBy(() -> new AgentLoopBuilder().model(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("model(LlmConfig...)")
                .hasMessageContaining("ai.mindconnect:mc-llm-builder");
    }

    private static void assertNotOnClassPath() {
        assertThatThrownBy(() -> Class.forName("ai.mindconnect.llm.builder.LlmGatewayBuilder"))
                .as("mc-llm-builder is not on the test class path").isInstanceOf(ClassNotFoundException.class);
    }
}
