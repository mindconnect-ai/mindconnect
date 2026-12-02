package ai.mindconnect.agent.loop.adapter.llm;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.llm.model.domain.LlmCallEvent;

/**
 * Hears every provider call as the LLM gateway reports it — the request as
 * it went out, the events that came back, what it cost — together with the
 * request it was made for — the session's turn id. Here, beside the adapter,
 * because the shape of that report is the gateway's and the provider's.
 *
 * <p>Called once per provider call, so more than once for a model call the
 * gateway retried, and on the thread of the turn after the model call has
 * ended: the turn's namespace is bound, and the turn can be looked up.
 */
@FunctionalInterface
public interface LlmCallTraceListener {

    /** For a runtime that keeps no such traces. */
    LlmCallTraceListener NONE = (turnId, event) -> { };

    void onCall(TurnId turnId, LlmCallEvent event);
}
