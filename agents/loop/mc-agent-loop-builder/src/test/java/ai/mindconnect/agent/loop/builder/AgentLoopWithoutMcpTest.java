package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;

/**
 * A program with the builder and the LLM gateway but without {@code mc-agent-tools-mcp}, an
 * optional dependency: the surefire configuration of this module leaves it off the test class path
 * of the default execution. The program cannot name an {@code McpServer} then, so
 * {@code mcpServer(...)} is out of its reach; what is in reach must not need the module.
 */
class AgentLoopWithoutMcpTest {

    @Test
    void a_loop_on_a_chat_gateway_is_built_and_answers_without_the_mcp_module() throws Exception {
        assertThatThrownBy(() -> Class.forName("ai.mindconnect.agent.tools.mcp.McpToolResolver"))
                .as("mc-agent-tools-mcp is not on the test class path").isInstanceOf(ClassNotFoundException.class);
        LlmChatGateway chatGateway = (request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("answered on " + request.configName()));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };

        try (AgentLoop loop = new AgentLoopBuilder().chatGateway(chatGateway).defaultModel("fast")
                .instructions("Greet.").build()) {
            assertThat(loop.ask(new InMemoryTurnJournal(), "Hi")).isEqualTo("answered on fast");
        }
    }
}
