package ai.mindconnect.agent.loop.port.out;

import java.util.OptionalInt;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * The one way to the model, for the bare loop and the session alike.
 * {@code turnId} and {@code sessionId} tell the implementation who it
 * works for: what to cancel, which turn a stored attachment belongs to. A
 * call no turn makes, such as a session's title, names the task that makes
 * it in place of a turn.
 *
 * <p>Instructions, tools and the agent's model settings come with every
 * call, in the {@link LlmPrompt} the round puts together: the implementation
 * holds none of its own, so a capability that adds a tool or a line of
 * instructions does it in one place, and the model is named once, on the
 * agent.
 */
public interface ModelGateway {

    /**
     * Asks the model. Blocks until the answer is complete — which can take
     * minutes, and is therefore where a {@link #cancel} must actually arrive. A turn
     * can also be told to stop while nothing of it is in flight, when {@link #cancel}
     * finds nothing to abort: an implementation reads {@code cancelRequested} once
     * {@link #cancel} can reach its call — a stop is before that moment and is read,
     * or after it and aborts the call — and ends the call of a turn told to stop as an
     * aborted one, without asking the model. A gateway around another hands
     * {@code cancelRequested} on; one whose call answers at once and knows no stopping
     * leaves it unread.
     *
     * @param turnEventListener where a streaming implementation reports the answer as
     *               it arrives: {@code TurnStreamEvent.TextDelta} and
     *               {@code TurnStreamEvent.Thinking}. The complete answer is
     *               still what this method returns.
     * @param cancelRequested whether the turn was told to stop, as it stands when asked;
     *               a call no turn makes is never told to
     */
    LlmAnswer ask(TurnId turnId, SessionId sessionId, LlmPrompt prompt, TurnEventListener turnEventListener,
                  BooleanSupplier cancelRequested);

    /**
     * How many tokens the model these settings name can read at once; empty
     * when the implementation does not know. The session's memory sizes what
     * it sends by it; the bare loop never asks.
     */
    default OptionalInt contextWindowTokens(ModelSettings settings) {
        return OptionalInt.empty();
    }

    /**
     * Aborts the call of {@code turnId} that is in flight, from another
     * thread: close the live connection instead of waiting for the last
     * token. The aborted {@link #ask} returns what it has — the text so far,
     * or no message at all — {@linkplain LlmAnswer#truncated() truncated}, and
     * never a tool call it did not receive completely. Nothing in flight:
     * nothing to do.
     */
    void cancel(TurnId turnId);
}
