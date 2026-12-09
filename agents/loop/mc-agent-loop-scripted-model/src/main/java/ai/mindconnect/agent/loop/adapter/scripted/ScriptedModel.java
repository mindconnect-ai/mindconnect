package ai.mindconnect.agent.loop.adapter.scripted;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * A model a test speaks for: each call takes the next step of the script — an answer, a request for
 * tool calls, a failure — and every call is kept, so the test can read what the model was offered
 * and told. Given to a builder's {@code modelGateway(...)} instead of a real model:
 *
 * <pre>{@code
 * ScriptedModel model = new ScriptedModel()
 *         .callTool("look_up_ticket", Map.of("key", "SUP-42"))
 *         .answer("SUP-42 is open.");
 * try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).build()) {
 *     SessionId session = runtime.sessionService().open(SessionSpec.of(agent)).id();
 *     assertThat(runtime.turnService().ask(session, "How is SUP-42?")).isEqualTo("SUP-42 is open.");
 * }
 * assertThat(model.requests().get(1).messages().getLast().text()).contains("open");
 * }</pre>
 *
 * <p>A tool call is one step, and the loop runs the tool and asks again: the step after it answers
 * with the result in the messages. A call that finds no step left waits up to ten seconds for the
 * test to add one — a test may answer while a call is under way ({@link #nextRequest}) — and then
 * fails; {@link #alwaysAnswer} answers such calls at once instead. A sub-agent, or any call a
 * {@link #forRequests predicate} picks out, has a script of its own. Each answer reports the usage
 * {@link #usage} last set, 10 input and 1 output tokens until then, and names the model the agent's
 * settings name, as a real gateway names the model that answered.
 *
 * <p>The session runtime asks the model on its own too — a session's title after its first turn.
 * Such a call takes a step like any other: build the runtime without the plugin, or give it a
 * script of its own with {@link #forRequests}.
 *
 * <p>Safe for the threads a runtime calls it from; a step added while a call waits is that call's.
 */
public final class ScriptedModel implements ModelGateway {

    private static final Duration WAIT = Duration.ofSeconds(10);

    /**
     * One call of the model, as it came in.
     *
     * @param turnId who the call is for: the turn's id, or the name of a background task with
     *               the session's id, such as {@code session-title-<session>}
     */
    public record Request(TurnId turnId, SessionId sessionId, LlmPrompt prompt) {

        public String instructions() {
            return prompt.instructions();
        }

        /** The tools the model was offered. */
        public List<ToolDefinition> tools() {
            return prompt.tools();
        }

        /** Which of the tools the model may call in this request. */
        public ToolChoice toolChoice() {
            return prompt.toolChoice();
        }

        public List<String> toolNames() {
            return prompt.tools().stream().map(ToolDefinition::name).toList();
        }

        /** The conversation the model was told, oldest first. */
        public List<TurnMessage> messages() {
            return prompt.history();
        }

        /** What the user said in the conversation, oldest first. */
        public List<String> userTexts() {
            return prompt.history().stream()
                    .filter(message -> message.type() == TurnMessage.Type.USER)
                    .map(TurnMessage::text)
                    .toList();
        }
    }

    private sealed interface Step permits Reply, Failure, Held {
    }

    private record Reply(TurnMessage message, Usage usage, boolean streamed) implements Step {
    }

    private record Failure(RuntimeException failure) implements Step {
    }

    /** A step given once {@code release} completes or, without one, {@code delay} has passed. */
    private record Held(Future<?> release, Duration delay, Step step) implements Step {
    }

    private record Route(Predicate<Request> which, ScriptedModel script) {
    }

    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<Route> routes = new CopyOnWriteArrayList<>();
    private final List<Request> requests = new ArrayList<>();
    private int handedOut;
    private int generatedCallIds;
    private Usage usage = Usage.of(10, 1);
    private Held holding;
    private Reply always;

    /** The next step: the model answers {@code text}. */
    public ScriptedModel answer(String text) {
        return answer(TurnMessage.assistant(text));
    }

    /** The next step: the model answers with this message — tool calls built by hand, for one. */
    public synchronized ScriptedModel answer(TurnMessage message) {
        return add(new Reply(message, usage, false));
    }

    /** The next step: the model answers {@code text}, streaming it word by word before the answer returns. */
    public synchronized ScriptedModel streamAnswer(String text) {
        return add(new Reply(TurnMessage.assistant(text), usage, true));
    }

    /** The next step: the model calls the tool, under a call id the script makes up ({@code call-1}, {@code call-2}). */
    public synchronized ScriptedModel callTool(String toolName, Map<String, Object> arguments) {
        return callTool("call-" + ++generatedCallIds, toolName, arguments);
    }

    /** The next step: the model calls the tool under {@code callId}. */
    public synchronized ScriptedModel callTool(String callId, String toolName, Map<String, Object> arguments) {
        return answer(TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments))));
    }

    /** The next step: the call fails as a provider's would, with a failure of this kind. */
    public ScriptedModel fail(TurnFailure.Kind kind, String message) {
        return fail(new TurnFailedException(new TurnFailure(kind, message), null));
    }

    /** The next step: the call throws {@code failure}. */
    public synchronized ScriptedModel fail(RuntimeException failure) {
        return add(new Failure(failure));
    }

    /**
     * The step added next is given only once {@code release} completes. A call cut off while it
     * waits — its turn stops, its runtime closes — leaves the step for the next call.
     */
    public synchronized ScriptedModel hold(Future<?> release) {
        holding = new Held(release, null, null);
        return this;
    }

    /** The step added next is given only {@code delay} after the call came in; cut off, as {@link #hold}. */
    public synchronized ScriptedModel holdFor(Duration delay) {
        holding = new Held(null, delay, null);
        return this;
    }

    /** The usage the answers added from now on report. */
    public synchronized ScriptedModel usage(long inputTokens, long outputTokens) {
        usage = Usage.of(inputTokens, outputTokens);
        return this;
    }

    /** What every call the script has no step for is answered, at once and as often as asked. */
    public synchronized ScriptedModel alwaysAnswer(String text) {
        always = new Reply(TurnMessage.assistant(text), usage, false);
        notifyAll();
        return this;
    }

    /**
     * The calls of the agent whose instructions start with {@code instructionsStart} — a sub-agent,
     * whichever of the agents asks first — take their steps from {@code script}, and are kept there.
     */
    public ScriptedModel forAgent(String instructionsStart, ScriptedModel script) {
        return forRequests(request -> request.instructions().startsWith(instructionsStart), script);
    }

    /**
     * The calls {@code which} picks out take their steps from {@code script}, and are kept there, not
     * here. The first route that picks a call takes it.
     */
    public ScriptedModel forRequests(Predicate<Request> which, ScriptedModel script) {
        routes.add(new Route(which, script));
        return this;
    }

    /** The calls this script answered, oldest first; not those a {@link #forRequests route} took. */
    public synchronized List<Request> requests() {
        return List.copyOf(requests);
    }

    /**
     * The call after the one this method returned last, waited for up to ten seconds: how a test
     * follows the model call by call while it answers them.
     *
     * @throws IllegalStateException if the model is not asked in time
     */
    public synchronized Request nextRequest() throws InterruptedException {
        if (!awaitRequest(WAIT)) {
            throw new IllegalStateException("The model was not asked within " + WAIT.toSeconds() + " seconds");
        }
        return requests.get(handedOut++);
    }

    /** Whether the model is asked within {@code wait}; a call that comes counts as returned by {@link #nextRequest}. */
    public synchronized boolean isAskedWithin(Duration wait) throws InterruptedException {
        if (!awaitRequest(wait)) {
            return false;
        }
        handedOut++;
        return true;
    }

    @Override
    public LlmAnswer ask(TurnId turnId, SessionId sessionId, LlmPrompt prompt, TurnEventListener turnEventListener,
                         BooleanSupplier cancelRequested) {
        if (cancelRequested.getAsBoolean()) {
            // Cut off as a real call is: the model was not asked, so the call takes no step and is not kept.
            return new LlmAnswer(List.of(), Usage.ZERO, true);
        }
        Request request = new Request(turnId, sessionId, prompt);
        for (Route route : routes) {
            if (route.which().test(request)) {
                return route.script().ask(turnId, sessionId, prompt, turnEventListener, cancelRequested);
            }
        }
        Step step = next(request);
        while (step instanceof Held held) {
            step = released(held);
        }
        return switch (step) {
            case Failure failure -> throw failure.failure();
            case Reply reply -> answered(reply, prompt, turnEventListener);
            case Held held -> throw new IllegalStateException("A held step is released above");
        };
    }

    /** Nothing to abort: a call answers at once, and one that is held stays held. */
    @Override
    public void cancel(TurnId turnId) {
    }

    private ScriptedModel add(Step step) {
        steps.add(holding == null ? step : new Held(holding.release(), holding.delay(), step));
        holding = null;
        notifyAll();
        return this;
    }

    private synchronized Step next(Request request) {
        requests.add(request);
        notifyAll();
        long deadline = System.nanoTime() + WAIT.toNanos();
        try {
            while (steps.isEmpty() && always == null) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    throw new IllegalStateException("The script has no step left for the call of " + request.turnId());
                }
                wait(Math.max(1, left / 1_000_000));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the script's next step", e);
        }
        return steps.isEmpty() ? always : steps.poll();
    }

    private Step released(Held held) {
        try {
            if (held.release() == null) {
                Thread.sleep(held.delay());
            } else {
                held.release().get();
            }
            return held.step();
        } catch (InterruptedException e) {
            synchronized (this) {
                steps.addFirst(held);
            }
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The call was cut off while its step was held", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The release of a held step failed", e.getCause());
        }
    }

    private static LlmAnswer answered(Reply reply, LlmPrompt prompt, TurnEventListener turnEventListener) {
        String model = prompt.modelSettings().model();
        TurnMessage message = reply.message().withModel(model, model);
        if (reply.streamed()) {
            for (String word : message.text().split("(?<= )")) {
                turnEventListener.onEvent(new TurnStreamEvent.TextDelta(word));
            }
        }
        return LlmAnswer.of(List.of(message), reply.usage());
    }

    private boolean awaitRequest(Duration wait) throws InterruptedException {
        long deadline = System.nanoTime() + wait.toNanos();
        while (requests.size() <= handedOut) {
            long left = deadline - System.nanoTime();
            if (left <= 0) {
                return false;
            }
            wait(Math.max(1, left / 1_000_000));
        }
        return true;
    }
}
