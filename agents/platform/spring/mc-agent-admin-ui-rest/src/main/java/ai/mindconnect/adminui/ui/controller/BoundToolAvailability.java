package ai.mindconnect.adminui.ui.controller;

import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.AskUserTool;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * Whether a tool an agent binds is there in this installation, as the Tools tab marks it: blank when it
 * is, "switched off" when the installation knows it but does not offer it here, "unavailable" when it
 * lacks what it needs (a key nobody set), "missing" when no tool source knows the name. The same
 * distinction the session's binding check logs at an agent's first turn.
 */
final class BoundToolAvailability implements Function<ToolBinding, String> {

    /** The tools the session's plugins give by themselves, which the tool registry does not hold. */
    private static final Set<String> RUNTIME_TOOLS = Stream.of(
                    AgentSetting.DERIVED_TOOLS.stream(),
                    SubAgentPlugin.catalogued().stream().map(ToolDefinition::name),
                    Stream.of(ToolResultPlugin.FETCH_TOOL, SkillToolResolver.TOOL, AskUserTool.NAME,
                            AttachmentPlugin.VIEW_TOOL))
            .flatMap(Function.identity()).collect(Collectors.toUnmodifiableSet());

    private final ToolRegistry registry;
    private final Set<String> offered;
    private final Set<String> known;

    private BoundToolAvailability(ToolRegistry registry) {
        this.registry = registry;
        this.offered = registry.knownToolNames();
        this.known = registry.root().knownToolNames();
    }

    /** The availability of the tools as {@code registry} sees them now, the layers that switch tools off included. */
    static BoundToolAvailability of(ToolRegistry registry) {
        return new BoundToolAvailability(registry);
    }

    @Override
    public String apply(ToolBinding binding) {
        String toolName = AliasTool.registryName(binding);
        if (offered.contains(toolName) || RUNTIME_TOOLS.contains(toolName)) {
            return "";
        }
        if (known.contains(toolName)) {
            return "switched off";
        }
        return registry.root().unavailableBecause(toolName).isPresent() ? "unavailable" : "missing";
    }
}
