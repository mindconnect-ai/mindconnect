package ai.mindconnect.agent.loop.domain;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;

/**
 * A tool call that cannot go on without someone outside: whether a tool may
 * run, a question to the user, a hand-off to a human colleague, a login. The
 * turn stops and comes back with it, and goes on when the caller resumes it
 * with an {@link InterruptionAnswer}. Nothing waits in a thread meanwhile. The
 * question is a message of the turn ({@link TurnMessage.Type#INTERRUPTION}),
 * in a bare loop's journal as in a session, so between it and the answer may
 * lie a minute or a restart — as long as the journal lasts.
 *
 * <p>One value for the bare loop and for the session: the {@link #kind}
 * tells a caller how to show it and what an answer looks like; what becomes
 * of the answer follows from the kind too — for {@link #TOOL_APPROVAL} it
 * decides whether the call runs, for every other kind the answer IS the
 * call's result. {@link #toolApproval()} and {@link #question()} read the
 * loop's own two kinds.
 *
 * @param turnId    the turn whose call waits — a sub-agent's turn when the
 *                  call is one of its
 * @param sessionId the session of that turn, which a caller answers in
 * @param kind      what is asked; {@link #TOOL_APPROVAL} and
 *                  {@link #USER_INPUT} are the loop's own, a tool may bring
 *                  others
 * @param call      the call that waits; never {@code null}, its id is the interruption's
 * @param details   what whoever answers needs to know — the reason a tool
 *                  needs approval, the question to the user
 * @param messageId the message the question is ({@link TurnMessage#id()}), which tells two
 *                  questions of one call apart; {@code null} where only what is asked is known
 * @param requestedAt when the question was asked: when its message was kept; {@code null} where
 *                    that is not known — a bare loop's journal keeps no time, nor does the
 *                    question as it is told the moment it is asked
 */
public record Interruption(TurnId turnId, SessionId sessionId, String kind, ToolCall call,
                           Map<String, Object> details, String messageId, Instant requestedAt) {

    /** A tool may not run unasked: the answer says whether it runs. */
    public static final String TOOL_APPROVAL = "tool_approval";

    /** The agent asks the user something: the answer is what the user said. */
    public static final String USER_INPUT = "user_input";

    /** In the details of a {@link #USER_INPUT}: what the agent asks. */
    public static final String QUESTION = "question";

    /** In the details of a {@link #TOOL_APPROVAL}: the arguments the tool runs with, its binding's fixed ones in. */
    public static final String ARGUMENTS = "arguments";

    /** In the details of a {@link #TOOL_APPROVAL}: {@code false} where an approval for the session would not count. */
    public static final String FOR_SESSION = "forSession";

    public Interruption {
        Objects.requireNonNull(call, "An interruption is a tool call that waits: call must not be null");
        details = Map.copyOf(details);
    }

    /**
     * What an answer names ({@link InterruptionAnswer#interruptionId()}): the call that waits. A
     * call waits for one thing at a time, so an answer answers what its call asked last — a call
     * that asks a second time is answered under the same id.
     */
    public String id() {
        return call.callId();
    }

    /** This question, asked at {@code at}: the time its message was kept. */
    public Interruption withRequestedAt(Instant at) {
        return new Interruption(turnId, sessionId, kind, call, details, messageId, at);
    }

    /** The call that waits for approval, for a {@link #TOOL_APPROVAL}; empty for every other kind. */
    public Optional<ToolCall> toolApproval() {
        return TOOL_APPROVAL.equals(kind) ? Optional.of(call) : Optional.empty();
    }

    /** The arguments the tool runs with, which a person approves; the model's where nobody said more. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> runsWith() {
        return details.get(ARGUMENTS) instanceof Map<?, ?> arguments ? (Map<String, Object>) arguments : call.arguments();
    }

    /** Whether "allow for this session" would count for this approval; one asked before it was said counts. */
    public boolean approvableForSession() {
        return !Boolean.FALSE.equals(details.get(FOR_SESSION));
    }

    /** What the agent asks the user, for a {@link #USER_INPUT}; empty for every other kind. */
    public Optional<String> question() {
        return USER_INPUT.equals(kind) && details.get(QUESTION) instanceof String question
                ? Optional.of(question) : Optional.empty();
    }
}
