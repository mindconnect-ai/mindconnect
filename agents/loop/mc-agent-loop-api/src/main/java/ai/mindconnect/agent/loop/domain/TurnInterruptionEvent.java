package ai.mindconnect.agent.loop.domain;

import java.util.Map;

import ai.mindconnect.agent.SessionId;

/**
 * The turn stops to ask somebody and stands still until it is resumed with
 * an answer to {@link #interruptionId}. The loop itself only sees a call that has
 * not answered yet; whoever runs the tools knows that somebody is asked, and
 * tells so with one of these.
 *
 * <p>The id goes out under both {@code requestId} and {@code callId}: an
 * interruption is named by the call that waits.
 */
public sealed interface TurnInterruptionEvent extends TurnStreamEvent {

    /** What an answer names, to say which question it answers: the {@link Interruption#id()}, the id of the call that waits. */
    String interruptionId();

    /** The tool of the call that waits. */
    String toolName();

    /**
     * A tool call waits for somebody's approval.
     *
     * @param originSessionId the session the call was made in — a sub-agent's, when one asks
     * @param turnId          the turn whose call waits, which is resumed with the answer — a sub-agent's,
     *                        when one asks
     * @param arguments       the arguments the tool runs with ({@link Interruption#runsWith()})
     * @param forSession      whether "allow for this session" would count ({@link Interruption#approvableForSession()})
     */
    record ApprovalRequested(String interruptionId, String toolName, Map<String, Object> arguments,
                             SessionId originSessionId, TurnId turnId, boolean forSession) implements TurnInterruptionEvent {
        @Override public String kind() {
            return "approval_requested";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("requestId", interruptionId, "callId", interruptionId, "toolName", toolName,
                    "arguments", arguments, "originSessionId", originSessionId, "turnId", turnId,
                    "forSession", forSession);
        }
    }

    /**
     * The turn asks something that is no tool approval — a question to the
     * user, or what a tool of its own kind asks.
     */
    record InputRequested(String interruptionId, String interruptionKind, String toolName,
                          Map<String, Object> details) implements TurnInterruptionEvent {
        @Override public String kind() {
            return "input_requested";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("requestId", interruptionId, "interruptionKind", interruptionKind,
                    "callId", interruptionId, "toolName", toolName, "details", details);
        }
    }
}
