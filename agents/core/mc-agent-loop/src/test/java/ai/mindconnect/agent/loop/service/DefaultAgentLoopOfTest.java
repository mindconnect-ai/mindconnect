package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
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
            public List<ToolDefinition> tools() {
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
}
