package ai.mindconnect.agent.loop.port.out;

import static java.util.Objects.requireNonNull;

import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * One call of the model through the {@link ModelGateway}: who it works for, what it asks, where the answer streams
 * to and whether the turn was told to stop. It may grow a component in a minor release; build it with
 * {@link #of} and the {@code with…} methods, not the canonical constructor.
 *
 * @param turnId          the turn the call belongs to — what {@link ModelGateway#cancel} names; a call no turn makes,
 *                        such as a session's title, names the task that makes it
 * @param sessionId       the session the call works for: which session a stored attachment belongs to
 * @param prompt          instructions, tools, messages and the agent's model settings
 * @param listener        where a streaming implementation reports the answer as it arrives:
 *                        {@code TurnStreamEvent.TextDelta} and {@code TurnStreamEvent.Thinking}
 * @param cancelRequested whether the turn was told to stop, as it stands when asked; a call no turn makes is
 *                        never told to
 */
public record ModelRequest(TurnId turnId, SessionId sessionId, LlmPrompt prompt, TurnEventListener listener,
                           BooleanSupplier cancelRequested) {

    public ModelRequest {
        requireNonNull(turnId, "turnId");
        requireNonNull(sessionId, "sessionId");
        requireNonNull(prompt, "prompt");
        requireNonNull(listener, "listener");
        requireNonNull(cancelRequested, "cancelRequested");
    }

    /** The prompt for the turn of the session, with nobody listening and never told to stop. */
    public static ModelRequest of(TurnId turnId, SessionId sessionId, LlmPrompt prompt) {
        return new ModelRequest(turnId, sessionId, prompt, event -> { }, () -> false);
    }

    public ModelRequest withListener(TurnEventListener listener) {
        return new ModelRequest(turnId, sessionId, prompt, listener, cancelRequested);
    }

    public ModelRequest withCancelRequested(BooleanSupplier cancelRequested) {
        return new ModelRequest(turnId, sessionId, prompt, listener, cancelRequested);
    }

    public ModelRequest withPrompt(LlmPrompt prompt) {
        return new ModelRequest(turnId, sessionId, prompt, listener, cancelRequested);
    }
}
