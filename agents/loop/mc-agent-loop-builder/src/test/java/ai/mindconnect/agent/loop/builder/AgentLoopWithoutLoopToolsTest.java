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

/**
 * A program with the builder and a model but without {@code mc-agent-loop-tools}, an optional
 * dependency: the surefire configuration of this module leaves it off the test class path, so
 * every test here runs as such a program does.
 */
class AgentLoopWithoutLoopToolsTest {

    @Test
    void a_loop_is_built_and_answers_without_the_built_in_tools_module() throws Exception {
        assertThatThrownBy(() -> Class.forName("ai.mindconnect.agent.loop.adapter.tool.BuiltInTools"))
                .as("mc-agent-loop-tools is not on the test class path").isInstanceOf(ClassNotFoundException.class);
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
}
