package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A program with the builder alone, without {@code mc-agent-loop-llm} and without any other optional
 * dependency — nor the modules only they bring: the surefire execution {@code without-optional-modules}
 * of this module runs this test alone with all of them left off the class path. Its model is a
 * {@link ModelGateway} of its own.
 */
class AgentLoopWithoutLoopLlmTest {

    @Test
    void a_loop_on_a_model_gateway_of_its_own_is_built_and_answers_with_no_optional_module() throws Exception {
        assertNotOnClassPath();
        ModelGateway hello = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("Hello.")), Usage.of(1, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };

        try (AgentLoop loop = new AgentLoopBuilder().modelGateway(hello).instructions("Greet.").build()) {
            assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("Hello.");
        }
    }

    @Test
    void a_chat_gateway_says_the_loop_llm_module_is_missing() {
        assertNotOnClassPath();
        LlmChatGateway chatGateway = (request, handler, cancellation, listener) -> {
            throw new AssertionError("not asked");
        };

        assertThatThrownBy(() -> new AgentLoopBuilder().chatGateway(chatGateway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chatGateway(LlmChatGateway)")
                .hasMessageContaining("ai.mindconnect:mc-agent-loop-llm");
    }

    @Test
    void a_model_from_a_config_says_the_loop_llm_module_is_missing() {
        assertNotOnClassPath();
        LlmConfig config = LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model("gpt-test")
                .apiKey("key").build();

        assertThatThrownBy(() -> new AgentLoopBuilder().model(config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("model(LlmConfig...)")
                .hasMessageContaining("ai.mindconnect:mc-agent-loop-llm");
    }

    private static void assertNotOnClassPath() {
        List.of("ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway", "ai.mindconnect.llm.builder.LlmGatewayBuilder",
                "ai.mindconnect.agent.loop.adapter.tool.BuiltInTools", "ai.mindconnect.agent.tools.mcp.McpToolResolver",
                "ai.mindconnect.llm.gateway.LlmGatewayPlugin").forEach(name ->
                assertThatThrownBy(() -> Class.forName(name))
                        .as(name + " is not on the test class path").isInstanceOf(ClassNotFoundException.class));
    }
}
