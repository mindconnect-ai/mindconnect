package ai.mindconnect.agent.loop.domain;

import java.util.Map;

import ai.mindconnect.agent.SessionId;

/**
 * The turn stops to ask somebody and stands still until it is resumed with
 * an answer to {@link #interruptionId}. The question itself is a message of the
 * turn, told as every message is; a session tells one of these beside it, for
 * whoever shows the request as it is asked.
 *
 * <p>The id goes out as {@code callId}: an interruption is named by the call that waits.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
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
            return StreamEvent.detailsOf("callId", interruptionId, "toolName", toolName,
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
            return StreamEvent.detailsOf("callId", interruptionId, "interruptionKind", interruptionKind, "toolName", toolName, "details", details);
        }
    }
}
