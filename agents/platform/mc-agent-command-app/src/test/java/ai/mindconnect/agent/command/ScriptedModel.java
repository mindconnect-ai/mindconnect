package ai.mindconnect.agent.command;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;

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
 * answer of the script — a message, a message it streams first, or a failure. An agent whose
 * instructions start with what {@link #answerAs} names has a script of its own, so a sub-agent that
 * runs beside its caller takes its own answers whichever asks first.
 */
final class ScriptedModel implements ModelGateway {

    /** An answer whose text is streamed before it is returned, as a provider that streams does. */
    record Streamed(String text) {
    }

    /**
     * An answer given only once {@code release} completes, or {@code delay} has passed after the call
     * came in. A call cut off while it waits — its process ends — leaves the answer for the next one.
     *
     * @param release {@code null} to wait for {@code delay} instead
     */
    record Held(CompletableFuture<Void> release, Duration delay, Object answer) {

        static Held until(CompletableFuture<Void> release, Object answer) {
            return new Held(release, null, answer);
        }

        static Held after(Duration delay, Object answer) {
            return new Held(null, delay, answer);
        }
    }

    private final Deque<Object> script = new ArrayDeque<>();
    private final Map<String, Deque<Object>> agentScripts = new ConcurrentHashMap<>();
    /** What the turns asked, oldest first. */
    final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

    @Override
    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
        prompts.add(request);
        Object next = take(request.instructions());
        if (next instanceof Held held) {
            next = waitFor(request.instructions(), held);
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

    /** Answers for the agent whose instructions start with {@code instructions}. */
    synchronized ScriptedModel answerAs(String instructions, Object... answers) {
        agentScripts.computeIfAbsent(instructions, any -> new ArrayDeque<>()).addAll(List.of(answers));
        return this;
    }

    static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(new ToolCall(callId, toolName, arguments)));
    }

    private synchronized Object take(String instructions) {
        Object next = scriptOf(instructions).poll();
        if (next == null) {
            throw new IllegalStateException("The script has no answer left");
        }
        return next;
    }

    private Object waitFor(String instructions, Held held) {
        try {
            if (held.release() == null) {
                Thread.sleep(held.delay());
            } else {
                held.release().get();
            }
            return held.answer();
        } catch (InterruptedException e) {
            synchronized (this) {
                scriptOf(instructions).addFirst(held);
            }
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The call was cut off while it was held", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    private Deque<Object> scriptOf(String instructions) {
        return agentScripts.entrySet().stream().filter(entry -> instructions.startsWith(entry.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse(script);
    }
}
