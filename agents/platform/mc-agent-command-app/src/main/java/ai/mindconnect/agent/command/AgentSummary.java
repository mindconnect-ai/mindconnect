package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Locale;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;

/**
 * A stored agent as the agent commands print it.
 *
 * @param model the model config it names; {@code null} for the default model
 */
record AgentSummary(String name, String description, String status, String model, List<String> tools,
                    String instructions) {

    static AgentSummary of(ManagedAgent agent) {
        return new AgentSummary(agent.definition().name(), agent.definition().description(),
                agent.status().name().toLowerCase(Locale.ROOT), agent.definition().modelSettings().model(),
                agent.definition().tools().stream().map(ToolBinding::name).toList(), agent.definition().instructions());
    }

    /** One line of {@code mc agent list}. */
    String line() {
        return name + "  " + status + "  " + description;
    }

    /** What {@code mc agent show} prints. */
    String lines() {
        String separator = System.lineSeparator();
        return "agent: " + name + separator
                + "description: " + description + separator
                + "status: " + status + separator
                + "model: " + (model == null ? "(default)" : model) + separator
                + "tools: " + String.join(", ", tools) + separator
                + separator + instructions;
    }
}
