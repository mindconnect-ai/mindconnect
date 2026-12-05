package ai.mindconnect.agentrest.dto;

import java.time.Instant;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.session.view.TurnEventView;

/**
 * A question a tool call asks a person, as the REST API lists it and its frames carry it: one shape
 * for every kind, and for a question told as it is asked as for one read from the list. What is not
 * known where it is told is left out.
 *
 * @param id          what an answer names: the id of the call that waits
 * @param kind        what is asked: {@code tool_approval}, {@code user_input}, or a tool's own kind
 * @param toolName    the tool of the call that waits
 * @param details     what whoever answers needs to know — for a {@code tool_approval} the
 *                    {@code arguments} the tool runs with and whether an approval {@code forSession}
 *                    would count, for a {@code user_input} the {@code question}
 * @param sessionId   the session the call was made in — a sub-agent's when one asks
 * @param turnId      the turn whose call waits
 * @param requestedAt when the question was kept in its session; not known on the frame that
 *                    tells of it as it is asked
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record InterruptionJson(String id, String kind, String toolName, Map<String, Object> details,
                               String sessionId, String turnId, Instant requestedAt) {

    /** The question as the turn service lists it. */
    public static InterruptionJson of(Interruption open, Instant requestedAt) {
        return new InterruptionJson(open.id(), open.kind(), open.call().toolName(), open.details(),
                open.sessionId().value(), open.turnId().value(), requestedAt);
    }

    /** The question as it is told when its call asks. */
    public static InterruptionJson of(TurnEventView.InterruptionRequested asked) {
        return new InterruptionJson(asked.interruptionId(), asked.kind(), asked.toolName(), asked.details(),
                asked.sessionId().value(), asked.turnId().value(), null);
    }
}
