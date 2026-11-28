package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

class DefaultAgentLoopOfTest {

    @Test
    void runsTheToolTheModelAsksForAndAnswersWithItsResult() {
        ToolResolver tools = ToolResolver.of(List.of(Tool.of(
                new ToolDefinition("clock", "The time.", Map.of("type", "object")), arguments -> "12:00")));
        List<LlmPrompt> asked = new ArrayList<>();
        LlmProvider model = new LlmProvider() {
            private final AtomicInteger calls = new AtomicInteger();

            @Override
            public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
                asked.add(prompt);
                List<TurnMessage> history = prompt.history();
                if (calls.getAndIncrement() == 0) {
                    return LlmAnswer.of(List.of(TurnMessage.toolCalls(
                            List.of(new ToolCall("c1", "clock", Map.of())))), new Usage(1, 1));
                }
                return LlmAnswer.of(List.of(TurnMessage.assistant("It is " + history.getLast().text())), new Usage(1, 1));
            }

            @Override
            public void cancel(String requestId) {
            }
        };

        TurnOutcome outcome = DefaultAgentLoop.of(model, "Be brief.", tools)
                .start(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user("What time is it?"));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("It is 12:00");
        assertThat(asked).allSatisfy(prompt -> {
            assertThat(prompt.instructions()).isEqualTo("Be brief.");
            assertThat(prompt.tool()).extracting(ToolDefinition::name).containsExactly("clock");
        });
    }

    @Test
    void what_the_tool_resolver_adds_to_the_instructions_follows_the_instructions_in_every_model_call() {
        Tool clock = Tool.of(new ToolDefinition("clock", "The time.", Map.of("type", "object")), arguments -> "12:00");
        ToolResolver withGuidance = new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                return List.of(clock.definition());
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return Optional.of(clock).filter(tool -> tool.definition().name().equals(name));
            }

            @Override
            public String instructions() {
                return "Ask the clock before you answer.";
            }
        };
        List<String> rendered = new ArrayList<>();
        LlmProvider model = new LlmProvider() {
            @Override
            public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
                rendered.add(prompt.instructions());
                return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), new Usage(1, 1));
            }

            @Override
            public void cancel(String requestId) {
            }
        };

        DefaultAgentLoop.of(model, () -> "Be brief.", ToolResolver.firstOf(List.of(withGuidance)))
                .start(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user("Hi"));

        assertThat(rendered).containsExactly("Be brief.\n\nAsk the clock before you answer.");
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
        LlmProvider model = new LlmProvider() {
            @Override
            public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
                TurnMessage last = prompt.history().getLast();
                return last.type() == TurnMessage.Type.TOOL_RESULT
                        ? LlmAnswer.of(List.of(TurnMessage.assistant("Weather in " + last.text())), new Usage(1, 1))
                        : LlmAnswer.of(List.of(TurnMessage.toolCalls(List.of(new ToolCall("c1", "ask_user", Map.of())))),
                                new Usage(1, 1));
            }

            @Override
            public void cancel(String requestId) {
            }
        };
        AgentLoop loop = DefaultAgentLoop.of(model, "Ask when unsure.", ToolResolver.of(List.of(ask)));
        TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), event -> { });

        TurnOutcome waiting = loop.start(turn, TurnMessage.user("Weather?"));

        assertThat(waiting.waits()).isTrue();
        assertThat(waiting.interruption()).singleElement().satisfies(question -> {
            assertThat(question.kind()).isEqualTo(Interruption.USER_INPUT);
            assertThat(question.details()).containsEntry("question", "Which city?");
        });

        TurnOutcome answered = loop.resume(turn, InterruptionAnswer.text(waiting.interruption().get(0).id(), "Berlin"));

        assertThat(answered.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(answered.text()).isEqualTo("Weather in Berlin");
    }
}
