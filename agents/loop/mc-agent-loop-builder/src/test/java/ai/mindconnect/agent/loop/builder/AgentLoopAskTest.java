package ai.mindconnect.agent.loop.builder;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** A question in one call: the answer as text, a conversation that goes on, and a turn without an answer thrown. */
class AgentLoopAskTest {

    /** Answers with how many user messages it has seen, so a continued conversation shows. */
    private final ModelGateway counting = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            long said = prompt.history().stream().filter(m -> m.type() == TurnMessage.Type.USER).count();
            return LlmAnswer.of(List.of(TurnMessage.assistant(said + ": " + prompt.history().getLast().text())),
                    Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void asking_returns_the_answer_and_a_second_question_continues_the_conversation() {
        AgentLoop loop = new AgentLoopBuilder().modelGateway(counting).instructions("Be brief.")
                .toolResolver(ToolResolver.of()).build();
        InMemoryTurnJournal conversation = new InMemoryTurnJournal();

        assertThat(loop.ask(conversation, "Hello")).isEqualTo("1: Hello");
        assertThat(loop.ask(conversation, "Again")).isEqualTo("2: Again");
    }

    @Test
    void a_turn_that_waits_for_a_person_is_thrown_with_what_it_asks_and_can_be_resumed() {
        Tool ask = new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("ask_user", "Asks the user.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.interrupt(Interruption.USER_INPUT, Map.of("question", "Which city?"));
            }
        };
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                TurnMessage last = prompt.history().getLast();
                return last.type() == TurnMessage.Type.TOOL_RESULT
                        ? LlmAnswer.of(List.of(TurnMessage.assistant("Weather in " + last.text())), Usage.of(1, 1))
                        : LlmAnswer.of(List.of(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "ask_user", Map.of())))),
                                Usage.of(1, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };
        AgentLoop loop = new AgentLoopBuilder().modelGateway(model).instructions("Ask when unsure.")
                .toolResolver(ToolResolver.of(ask)).build();
        InMemoryTurnJournal conversation = new InMemoryTurnJournal();

        TurnNotCompletedException unanswered = catchThrowableOfType(TurnNotCompletedException.class,
                () -> loop.ask(conversation, "Weather?"));

        assertThat(unanswered.outcome().status()).isEqualTo(TurnOutcome.Status.INTERRUPTED);
        Interruption question = unanswered.outcome().interruptions().get(0);
        TurnOutcome answered = loop.resume(TurnContext.of(conversation), List.of(InterruptionAnswer.text(question.id(), "Berlin")));
        assertThat(answered.text()).isEqualTo("Weather in Berlin");
    }
}
