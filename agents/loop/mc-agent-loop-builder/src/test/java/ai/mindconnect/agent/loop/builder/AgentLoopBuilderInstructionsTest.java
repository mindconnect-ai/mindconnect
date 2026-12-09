package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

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
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

class AgentLoopBuilderInstructionsTest {

    @Test
    void runsTheToolTheModelAsksForAndAnswersWithItsResult() {
        ToolResolver tools = ToolResolver.of(List.of(Tool.of(
                new ToolDefinition("clock", "The time.", Map.of("type", "object")), arguments -> "12:00")));
        List<LlmPrompt> asked = new ArrayList<>();
        ModelGateway model = new ModelGateway() {
            private final AtomicInteger calls = new AtomicInteger();

            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                asked.add(prompt);
                List<TurnMessage> history = prompt.history();
                if (calls.getAndIncrement() == 0) {
                    return LlmAnswer.of(List.of(TurnMessage.toolCalls(
                            List.of(ToolCall.of("c1", "clock", Map.of())))), Usage.of(1, 1));
                }
                return LlmAnswer.of(List.of(TurnMessage.assistant("It is " + history.getLast().text())), Usage.of(1, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };

        TurnOutcome outcome = new AgentLoopBuilder().modelGateway(model).instructions("Be brief.")
                .toolResolver(tools).build()
                .run(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user("What time is it?"));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("It is 12:00");
        assertThat(asked).allSatisfy(prompt -> {
            assertThat(prompt.instructions()).isEqualTo("Be brief.");
            assertThat(prompt.tools()).extracting(ToolDefinition::name).containsExactly("clock");
        });
    }

    @Test
    void the_instructions_are_what_the_loop_is_given_whatever_tools_it_has() {
        Tool clock = Tool.of(new ToolDefinition("clock", "The time.", Map.of("type", "object")), arguments -> "12:00");
        List<String> rendered = new ArrayList<>();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                rendered.add(prompt.instructions());
                return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(1, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };

        new AgentLoopBuilder().modelGateway(model).instructions("Be brief.")
                .toolResolver(ToolResolver.of(clock)).build()
                .run(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user("Hi"));

        assertThat(rendered).containsExactly("Be brief.");
    }

    @Test
    void a_turn_whose_tool_asks_lists_the_question_and_goes_on_with_the_answer() {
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
                .toolResolver(ToolResolver.of(List.of(ask))).build();
        TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), event -> { });

        TurnOutcome waiting = loop.run(turn, TurnMessage.user("Weather?"));

        assertThat(waiting.waits()).isTrue();
        assertThat(waiting.interruptions()).singleElement().satisfies(question -> {
            assertThat(question.kind()).isEqualTo(Interruption.USER_INPUT);
            assertThat(question.details()).containsEntry("question", "Which city?");
        });

        TurnOutcome answered = loop.resume(turn, List.of(InterruptionAnswer.text(waiting.interruptions().get(0).id(), "Berlin")));

        assertThat(answered.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(answered.text()).isEqualTo("Weather in Berlin");
    }
}
