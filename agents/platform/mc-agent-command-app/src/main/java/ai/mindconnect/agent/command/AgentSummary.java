package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Locale;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * An agent as the agent commands print it.
 *
 * @param source   where it was found: {@code project}, {@code home}, {@code stored} or {@code built-in}
 * @param shadowed whether an agent of the same name found before it is the one a session is opened with
 * @param status   a stored agent's status; {@code null} for every other source
 * @param model    the model config it names; {@code null} for the default model
 */
record AgentSummary(String name, String source, boolean shadowed, String description, String status, String model,
                    List<String> tools, String instructions) {

    static AgentSummary of(LocalAgentResolver.FoundAgent found) {
        AgentDefinition agent = found.definition();
        return new AgentSummary(agent.name(), found.source(), found.shadowed(), agent.description(),
                found.stored() == null ? null : found.stored().status().name().toLowerCase(Locale.ROOT),
                agent.modelSettings().model(), agent.tools().stream().map(ToolBinding::name).toList(),
                agent.instructions());
    }

    /** One line of {@code mc agent list}. */
    String line() {
        return name + "  " + source + (shadowed ? " (shadowed)" : "") + "  " + description;
    }

    /** What {@code mc agent show} prints. */
    String lines() {
        String separator = System.lineSeparator();
        return "agent: " + name + separator
                + "source: " + source + separator
                + "description: " + description + separator
                + (status == null ? "" : "status: " + status + separator)
                + "model: " + (model == null ? "(default)" : model) + separator
                + "tools: " + String.join(", ", tools) + separator
                + separator + instructions;
    }
}
