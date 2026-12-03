package ai.mindconnect.agent.session.view;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnOutcome.IncompleteReason;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.TurnStatus;

/**
 * An event of a turn as a client shows it: what {@link TurnEventViewMapper} makes of the events
 * of a session's stream. The cases carry the names of the events they come from; what a client
 * does not show has no case.
 */
public sealed interface TurnEventView
        permits TurnEventView.AskingLlm, TurnEventView.TextDelta, TurnEventView.Thinking,
                TurnEventView.ToolCallStarted, TurnEventView.ToolCallResult, TurnEventView.ToolCallFailed,
                TurnEventView.ApprovalRequested, TurnEventView.ApprovalResolved, TurnEventView.TurnUsage,
                TurnEventView.Done, TurnEventView.Failed, TurnEventView.Cancelled, TurnEventView.Steered,
                TurnEventView.SubAgentStarted,
                TurnEventView.SubAgentDone, TurnEventView.SubAgentEvent {

    /** The model is asked. */
    record AskingLlm() implements TurnEventView {}

    /** A fragment of the answer text the model is writing. */
    record TextDelta(String text) implements TurnEventView {}

    /** A fragment of the model's readable reasoning. */
    record Thinking(String text) implements TurnEventView {}

    /** The first tool call of a model's request; the others show with their results. */
    record ToolCallStarted(String toolName, Map<String, Object> arguments) implements TurnEventView {}

    record ToolCallResult(String toolName, String result) implements TurnEventView {}

    record ToolCallFailed(String toolName, String error) implements TurnEventView {}

    /**
     * A tool call waits for an approval, shown with the turn whoever asks: its user answers it.
     *
     * @param originSessionId the session the call was made in — a sub-agent's when one asks
     * @param turnId          the turn whose call waits, which the answer resumes
     */
    record ApprovalRequested(String interruptionId, String toolName, Map<String, Object> arguments,
                             String originSessionId, String turnId, boolean forSession) implements TurnEventView {}

    /** An approval no longer waits, so whoever shows the request takes it away. */
    record ApprovalResolved(String interruptionId, String originSessionId, String turnId, Resolution resolution)
            implements TurnEventView {}

    /** What the turn has cost; only the turn's own. */
    record TurnUsage(long inputTokens, long outputTokens) implements TurnEventView {}

    /**
     * The turn came to its end, as {@code SessionStreamEvent.Done} says it.
     *
     * @param text     the answer; empty for a turn that ended without one
     * @param roundCap the round cap a completed turn reached, answering in a last call that could call
     *                 no tool; empty when it answered before
     */
    record Done(TurnStatus status, String text, Optional<IncompleteReason> incompleteReason,
                Optional<Integer> roundCap) implements TurnEventView {}

    /** The turn failed; {@code message} says why. */
    record Failed(String message) implements TurnEventView {}

    /** The turn was cancelled. */
    record Cancelled() implements TurnEventView {}

    /** A message of the user that entered the running turn, shown as the user's. */
    record Steered(String messageId, String text) implements TurnEventView {}

    /**
     * A sub-agent began.
     *
     * @param taskId       the task the sub-agent's turn runs as: the same for every event of that turn
     * @param subSessionId the sub-agent's own session
     */
    record SubAgentStarted(String taskId, String agentName, SessionId subSessionId) implements TurnEventView {}

    /** A sub-agent is over; {@code text} is its answer, the one its caller receives. */
    record SubAgentDone(String taskId, String agentName, SessionId subSessionId, String text)
            implements TurnEventView {}

    /** What a sub-agent's turn reports, under the task it runs as, however deep it is nested. */
    record SubAgentEvent(String taskId, TurnEventView inner) implements TurnEventView {}
}
