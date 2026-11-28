package ai.mindconnect.agent.loop.domain;

import java.util.Map;

/**
 * A tool call that cannot go on without someone outside: whether a tool may
 * run, a question to the user, a hand-off to a human colleague, a login. The
 * turn stops and comes back with it, and goes on when the caller resumes it
 * with an {@link InterruptionAnswer}. Nothing waits in a thread meanwhile:
 * between the question and the answer may lie a minute or a restart.
 *
 * <p>One value for the bare loop and for the session: the {@link #kind}
 * tells a caller how to show it and what an answer looks like; what becomes
 * of the answer follows from the kind too — for {@link #TOOL_APPROVAL} it
 * decides whether the call runs, for every other kind the answer IS the
 * call's result.
 *
 * @param turnId    the turn whose call waits — a sub-agent's turn when the
 *                  call is one of its
 * @param sessionId the session of that turn, which a caller answers in
 * @param kind      what is asked; {@link #TOOL_APPROVAL} and
 *                  {@link #USER_INPUT} are the loop's own, a tool may bring
 *                  others
 * @param call      the call that waits
 * @param details   what whoever answers needs to know — the reason a tool
 *                  needs approval, the question to the user
 */
public record Interruption(String turnId, String sessionId, String kind, ToolCall call,
                           Map<String, Object> details) {

    /** A tool may not run unasked: the answer says whether it runs. */
    public static final String TOOL_APPROVAL = "tool_approval";

    /** The agent asks the user something: the answer is what the user said. */
    public static final String USER_INPUT = "user_input";

    public Interruption {
        details = Map.copyOf(details);
    }

    /** What an answer names: the call that waits, since a call waits for one thing at a time. */
    public String id() {
        return call.callId();
    }
}
