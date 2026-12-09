package ai.mindconnect.agent.loop.domain;

/**
 * A task a tool hands to another agent, by the agent's name. It says only
 * who and what: whether the agent runs in this thread or as a turn of a
 * session of its own is decided by whoever executes the tool.
 *
 * @param sessionName      the sub-agent session to open, or with {@code continuesSession} to
 *                         continue; {@code null} for a made-up name. Only where agents run in
 *                         sessions
 * @param continuesSession whether the task goes into the existing session {@code sessionName}, so
 *                         the sub-agent still has what it said and read there
 * @param background       go on without waiting for the answer, which arrives later as a message
 *                         in the caller's session. Only where agents run in sessions
 */
public record AgentTask(String agentName, String task, String sessionName, boolean continuesSession,
                        boolean background) { }
