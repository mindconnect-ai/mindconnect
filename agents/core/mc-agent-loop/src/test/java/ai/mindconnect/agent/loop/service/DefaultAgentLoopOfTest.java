package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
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
        LlmProvider model = new LlmProvider() {
            private final AtomicInteger calls = new AtomicInteger();

            @Override
            public LlmAnswer ask(String requestId, String sessionId, List<TurnMessage> history, TurnEventListener events) {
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

        TurnOutcome outcome = DefaultAgentLoop.of(model, tools)
                .start(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user("What time is it?"));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("It is 12:00");
    }
}
