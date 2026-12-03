package ai.mindconnect.agentrest.dto;

import ai.mindconnect.agent.SessionId;
import java.time.Instant;

/**
 * An open approval question as a client draws it: the call, its arguments as
 * JSON, the session that asks and the one that shows it.
 *
 * @param requestId       the request's id, echoed into the response message
 * @param callId          the tool call awaiting the verdict
 * @param toolName        for "allow for this session" on the root session
 * @param content         the call's arguments as JSON — what the card shows
 * @param originSessionId the session whose conversation holds the waiting call
 * @param rootSessionId   the session whose chat shows the card
 * @param toolTaskId      not filled: {@code null}
 * @param requestedAt     not filled: {@code null}
 * @param forSession      whether "allow for this session" may answer it — whether the
 *                        approval would be remembered for the rest of the session
 */
public record ToolApproval(
        String requestId,
        String callId,
        String toolName,
        String content,
        SessionId originSessionId,
        SessionId rootSessionId,
        String toolTaskId,
        Instant requestedAt,
        boolean forSession) {

}
