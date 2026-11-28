package ai.mindconnect.agent.loop.domain;

import java.util.List;
import java.util.Map;

/**
 * What became of running a tool. Sealed because the executor has to know
 * every way a call can end: a result, a question that holds the call open,
 * or a hand-over to other agents.
 */
public sealed interface ToolOutput {

    /**
     * The tool gave something back. A failure is an output too: the model
     * reads it and reacts, the turn goes on.
     */
    record Completed(String text, boolean failed) implements ToolOutput { }

    /**
     * The tool cannot answer by itself — it has a question for the user,
     * hands off to a human. The call stays open, and the answer it is given
     * from outside is its result.
     *
     * @param kind what is asked, so that a caller knows how to show it and
     *             what an answer looks like
     */
    record Interrupted(String kind, Map<String, Object> details) implements ToolOutput {

        public Interrupted {
            details = Map.copyOf(details);
        }
    }

    /**
     * The tool hands the call to other agents: their answers are the call's
     * result — the one answer as it is, several together, each under the
     * name of its agent. This is what makes a sub-agent an ordinary tool: it
     * needs no way to start an agent, only to say which one it wants.
     */
    record Delegated(List<AgentTask> agentTask) implements ToolOutput {

        public Delegated {
            agentTask = List.copyOf(agentTask);
        }
    }

    static ToolOutput ok(String text) {
        return new Completed(text, false);
    }

    static ToolOutput failed(String error) {
        return new Completed(error, true);
    }

    static ToolOutput interrupt(String kind, Map<String, Object> details) {
        return new Interrupted(kind, details);
    }

    static ToolOutput delegate(AgentTask... agentTask) {
        return new Delegated(List.of(agentTask));
    }
}
