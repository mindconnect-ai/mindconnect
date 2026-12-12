package ai.mindconnect.agent.admin.ui.agent;

import java.util.Set;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * Agent screens, Tools tab: marks whether each bound tool is there in this installation (blank,
 * switched off, unavailable, missing).
 */
final class BoundToolAvailability implements Function<ToolBinding, String> {

    private final ToolRegistry registry;
    private final Set<String> offered;
    private final Set<String> known;
    private final Set<String> toolsThePluginsBring;

    private BoundToolAvailability(ToolRegistry registry, Set<String> toolsThePluginsBring) {
        this.registry = registry;
        this.toolsThePluginsBring = toolsThePluginsBring;
        this.offered = registry.knownToolNames();
        this.known = registry.root().knownToolNames();
    }

    static BoundToolAvailability of(ToolRegistry registry, Set<String> toolsThePluginsBring) {
        return new BoundToolAvailability(registry, toolsThePluginsBring);
    }

    @Override
    public String apply(ToolBinding binding) {
        String toolName = binding.toolName();
        if (offered.contains(toolName) || toolsThePluginsBring.contains(toolName)) {
            return "";
        }
        if (known.contains(toolName)) {
            return "switched off";
        }
        return registry.root().unavailableBecause(toolName).isPresent() ? "unavailable" : "missing";
    }
}
