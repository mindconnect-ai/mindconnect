package ai.mindconnect.agent.session.api.port.out;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;

/**
 * Opens the sessions in which agents do the tasks a tool call handed to them,
 * and finds them again by name. A tool only names agent, task and session;
 * which definition that name stands for for this caller, what the new session
 * takes over from the caller's, how deep sessions may nest and how sub-agent
 * sessions are named is a policy of whoever offers sub-agents, so the turn
 * service asks for it here and runs the turns in what it gets.
 */
public interface ChildSessionFactory {

    /**
     * Opens one session per task, all or none: every task is checked before
     * the first session is opened. Each is named as its task says, or gets a
     * name made up for it, unique among the caller's sub-agent sessions.
     *
     * @param callId the call that hands the tasks on, which each child session
     *               names so a conversation can show it under the call
     * @throws IllegalArgumentException when the caller may not hand one of the
     *         tasks on — an unknown agent, a chain of sub-agents too deep, a
     *         session name the caller already uses or two tasks use
     */
    List<Session> open(List<AgentTask> agentTasks, AgentDefinition caller, Session callerSession, String callId);

    /**
     * The caller's sub-agent session of that name; no other session can be
     * reached by name.
     *
     * @throws IllegalArgumentException when the caller has no sub-agent
     *         session of that name; the message lists the names it has
     */
    Session subAgentSession(String sessionName, Session callerSession);
}
