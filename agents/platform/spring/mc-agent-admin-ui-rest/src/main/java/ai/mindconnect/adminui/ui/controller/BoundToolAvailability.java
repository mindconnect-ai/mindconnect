package ai.mindconnect.adminui.ui.controller;

import java.util.Set;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * Whether a tool an agent binds is there in this installation, as the Tools tab marks it: blank when it
 * is, "switched off" when the installation knows it but does not offer it here, "unavailable" when it
 * lacks what it needs (a key nobody set), "missing" when no tool source knows the name. The same
 * distinction the session's binding check logs at an agent's first turn.
 */
final class BoundToolAvailability implements Function<ToolBinding, String> {

    private final ToolRegistry registry;
    private final Set<String> offered;
    private final Set<String> known;
    private final Set<String> pluginTools;

    private BoundToolAvailability(ToolRegistry registry, Set<String> pluginTools) {
        this.registry = registry;
        this.pluginTools = pluginTools;
        this.offered = registry.knownToolNames();
        this.known = registry.root().knownToolNames();
    }

    /**
     * The availability of the tools as {@code registry} sees them now, the layers that switch tools off included;
     * {@code pluginTools} are the names the session's plugins bring of their own, which the registry does not hold.
     */
    static BoundToolAvailability of(ToolRegistry registry, Set<String> pluginTools) {
        return new BoundToolAvailability(registry, pluginTools);
    }

    @Override
    public String apply(ToolBinding binding) {
        String toolName = AliasTool.registryName(binding);
        if (offered.contains(toolName) || pluginTools.contains(toolName)) {
            return "";
        }
        if (known.contains(toolName)) {
            return "switched off";
        }
        return registry.root().unavailableBecause(toolName).isPresent() ? "unavailable" : "missing";
    }
}
