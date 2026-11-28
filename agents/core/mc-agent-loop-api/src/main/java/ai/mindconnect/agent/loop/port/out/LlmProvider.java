package ai.mindconnect.agent.loop.port.out;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;

/**
 * The way to the model. {@code requestId} and {@code sessionId} tell the
 * implementation who it works for — which model, for instance.
 *
 * <p>Instructions and tools come with every call, in the {@link LlmPrompt}
 * the round puts together: the implementation holds none of its own, so a
 * capability that adds a tool or a line of instructions does it in one
 * place. This is also the RENDERING seam: the implementation turns the
 * prompt into the model's window — compression stubs, summaries, token
 * budget. The loop always passes the truth; what the model sees of it is
 * decided here, fresh every round.
 */
public interface LlmProvider {

    /**
     * Asks the model. Blocks until the answer is complete — which can take
     * minutes, and is therefore where a {@link #cancel} must actually arrive.
     *
     * @param events where a streaming implementation reports the answer as
     *               it arrives: {@code TurnStreamEvent.TextDelta} and
     *               {@code TurnStreamEvent.Thinking}. The complete answer is
     *               still what this method returns.
     */
    LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events);

    /**
     * Aborts the call of {@code requestId} that is in flight, from another
     * thread: close the live connection instead of waiting for the last
     * token. The aborted {@link #ask} returns what it has — the text so far,
     * or no message at all — and never a tool call it did not receive
     * completely. Nothing in flight: nothing to do.
     */
    void cancel(String requestId);
}
