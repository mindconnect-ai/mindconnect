package ai.mindconnect.agent.runtime.api.port.out;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;

/**
 * Opens the session in which an agent does a task a tool call handed to it.
 * A tool only names agent and task; which definition that name stands for
 * for this caller, what the new session takes over from the caller's and how
 * deep sessions may nest is a policy of whoever offers sub-agents, so the
 * engine asks for it here and runs the turn in what it gets.
 */
public interface ChildSessionFactory {

    /**
     * @param callId the call that hands the task on, which the child session
     *               names so a conversation can show it under the call
     * @throws IllegalArgumentException when the caller may not hand this task
     *         on — an unknown agent, a chain of sub-agents too deep
     */
    Session open(AgentTask agentTask, AgentDefinition caller, Session callerSession, String callId);
}
