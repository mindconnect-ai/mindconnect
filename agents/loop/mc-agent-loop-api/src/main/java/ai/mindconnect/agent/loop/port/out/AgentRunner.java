package ai.mindconnect.agent.loop.port.out;

import ai.mindconnect.agent.loop.domain.AgentTask;

/**
 * Lets an agent, by its name, do a task and gives back its answer: how a loop
 * carries out a tool call that hands its work to other agents. Where the agent
 * comes from and what it runs on is the runner's business — a loop of its own
 * in this thread, a turn in a session of its own somewhere else.
 */
@FunctionalInterface
public interface AgentRunner {

    /**
     * Runs the task to its end.
     *
     * @return the agent's answer
     * @throws IllegalArgumentException for an agent there is none of, or one
     *         that did not finish its task — what the model reads instead of
     *         an answer
     */
    String run(AgentTask agentTask);
}
