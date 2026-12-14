package ai.mindconnect.agent.api.service.agent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.common.DomainException;

/**
 * Which tool bindings an agent keeps when it is saved: each with an id, none that only names a tool the plugins offer
 * anyway, no two of one name, and no new one that reaches outside the namespace's directory.
 */
final class AgentToolBindingService {

    private final ManagementRuntime runtime;
    /** The names of the tools the session's plugins offer by themselves, as they stand at each call. */
    private final Supplier<Set<String>> pluginToolNames;

    AgentToolBindingService(ManagementRuntime runtime, Supplier<Set<String>> pluginToolNames) {
        this.runtime = runtime;
        this.pluginToolNames = pluginToolNames;
    }

    /**
     * {@code agent} with these tools, each with an id, without a bare binding of a tool the session's plugins
     * offer by themselves: the name alone adds nothing, while a binding that shapes such a tool stays. A tool
     * that is not one of {@code stored} as it was may not point a path outside the namespace's directory, nor
     * take the name of another tool; what is stored so already is left alone.
     */
    ManagedAgent withTools(ManagedAgent agent, List<ToolBinding> tools, List<ToolBinding> stored) {
        Set<String> derived = pluginToolNames.get();
        Optional<ToolPathConfinement> confinement = toolPathConfinement();
        Set<String> names = new HashSet<>();
        List<ToolBinding> kept = new ArrayList<>();
        for (ToolBinding given : tools) {
            ToolBinding tool = ToolBindingId.entry(given);
            if (derived.contains(tool.name()) && !shaped(tool)) continue;
            boolean changed = !stored.contains(tool);
            if (changed) confinement.ifPresent(area -> requireInside(area, tool));
            if (!names.add(tool.name()) && changed && !tool.name().isBlank()) {
                throw DomainException.invalid("Two tools are named '" + tool.name() + "': give one another name");
            }
            kept.add(tool);
        }
        return agent.withDefinition(agent.definition().withToolBindings(kept));
    }

    /** A tool written by whoever edits the agent would otherwise work anywhere on the host, {@code "/"} included. */
    private static void requireInside(ToolPathConfinement confinement, ToolBinding tool) {
        List<String> outside = confinement.outside(tool);
        if (!outside.isEmpty()) {
            throw DomainException.invalid("The override " + String.join(", ", outside)
                    + " must name a directory inside this namespace's own, " + confinement.area() + ".");
        }
    }

    private static boolean shaped(ToolBinding tool) {
        return tool.description().filter(description -> !description.isBlank()).isPresent()
                || !tool.overrides().isEmpty() || tool.needsApproval() || tool.deferred()
                || tool.maxResultChars().isPresent();
    }

    private Optional<ToolPathConfinement> toolPathConfinement() {
        return runtime.find(ToolPathConfinement.class);
    }
}
