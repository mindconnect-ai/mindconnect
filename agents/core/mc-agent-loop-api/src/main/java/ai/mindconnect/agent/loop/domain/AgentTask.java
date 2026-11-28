package ai.mindconnect.agent.loop.domain;

/**
 * A task a tool hands to another agent, by the agent's name. It says only
 * who and what: whether the agent runs in this thread or as a turn of a
 * session of its own is decided by whoever executes the tool.
 */
public record AgentTask(String agentName, String task) { }
