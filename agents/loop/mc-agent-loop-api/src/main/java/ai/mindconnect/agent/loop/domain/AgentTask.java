package ai.mindconnect.agent.loop.domain;

/**
 * A task a tool hands to another agent, by the agent's name. It says only
 * who and what: whether the agent runs in this thread or as a turn of a
 * session of its own is decided by whoever executes the tool.
 *
 * @param sessionName      the name of the sub-agent's session, where agents run in sessions: the
 *                         name for the session opened for the task, {@code null} to have one made
 *                         up; or, with {@code continuesSession}, the caller's sub-agent session the
 *                         task goes into. A loop keeps no sessions and takes neither
 * @param continuesSession whether the task goes into the existing session {@code sessionName}, so
 *                         the sub-agent still has what it said and read there, instead of starting
 *                         anew
 * @param background       whether the caller goes on at once instead of waiting for the answer,
 *                         which then arrives as a message in the caller's session. Only where
 *                         agents run in sessions; a loop always waits
 */
public record AgentTask(String agentName, String task, String sessionName, boolean continuesSession,
                        boolean background) { }
