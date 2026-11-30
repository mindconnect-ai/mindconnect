package ai.mindconnect.agent.command;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * A model the test speaks for, shared by every "process" of a test: each call takes the next
 * answer of the script — a message, a message it streams first, or a failure.
 */
final class ScriptedModel implements ModelGateway {

    /** An answer whose text is streamed before it is returned, as a provider that streams does. */
    record Streamed(String text) {
    }

    private final Deque<Object> script = new ArrayDeque<>();
    /** What the turns asked, oldest first. */
    final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

    @Override
    public synchronized LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
        prompts.add(request);
        Object next = script.poll();
        if (next == null) {
            throw new IllegalStateException("The script has no answer left");
        }
        if (next instanceof RuntimeException failure) {
            throw failure;
        }
        if (next instanceof Streamed streamed) {
            for (String word : streamed.text().split("(?<= )")) {
                events.onEvent(new TurnStreamEvent.TextDelta(word));
            }
            return LlmAnswer.of(List.of(TurnMessage.assistant(streamed.text())), new Usage(10, 2));
        }
        return LlmAnswer.of(List.of((TurnMessage) next), new Usage(10, 1));
    }

    @Override
    public void cancel(String requestId) {
    }

    synchronized ScriptedModel answer(Object... answers) {
        script.addAll(List.of(answers));
        return this;
    }

    static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(new ToolCall(callId, toolName, arguments)));
    }
}
