package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;

/**
 * A program with the builder and an LLM chat gateway but without {@code mc-agent-tools-mcp}, an
 * optional dependency: the surefire configuration of this module leaves it off the test class path,
 * so every test here runs as such a program does. The program cannot name an {@code McpServer}
 * then, so {@code mcpServer(...)} is out of its reach; what is in reach must not need the module.
 */
class SessionRuntimeWithoutMcpTest {

    @Test
    @Timeout(20)
    void a_runtime_on_a_chat_gateway_is_built_and_answers_without_the_mcp_module() {
        assertThatThrownBy(() -> Class.forName("ai.mindconnect.agent.tools.mcp.McpToolResolver"))
                .as("mc-agent-tools-mcp is not on the test class path").isInstanceOf(ClassNotFoundException.class);
        LlmChatGateway chatGateway = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("answered on " + request.configName()));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };

        try (SessionRuntime runtime = new SessionRuntimeBuilder().chatGateway(chatGateway).defaultModel("fast")
                .without(SessionTitleGeneratorPlugin.class).build()) {
            assertThat(runtime.turnService().ask(runtime.sessionService().open(SessionSpec.of(AgentDefinition.builder()
                    .name("assistant")
                    .description("Greets.")
                    .instructions("Greet.")
                    .model("fast")
                    .build())).id(), "Hi"))
                    .isEqualTo("answered on fast");
        }
    }
}
