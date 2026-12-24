package ai.mindconnect.agent.api.service.tool;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.schema.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The tool catalog of the caller's namespace: every tool the runtime can provide, what the namespace changed
 * about it, and a test call. Every user of the namespace reads the catalog; the runtime's settings service
 * refuses a change by anyone who may not manage the namespace, and a test call asks for the same right, since it
 * runs the tool for real.
 */
public final class ToolApiService {

    private static final Logger log = LoggerFactory.getLogger(ToolApiService.class);
    private static final Comparator<ToolView> CATALOG_ORDER = Comparator.comparing(ToolView::group)
            .thenComparing(ToolView::subgroup, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(ToolView::name);

    /** Where the tools that start sub-agents are listed: the runtime adds them to an agent, no registry holds them. */
    private static final String SUB_AGENT_GROUP = "agents";

    private final ManagementRuntime runtime;

    public ToolApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<ToolView> getTools() {
        ToolRegistry registry = registry();
        Map<String, ToolSettings> stored = settingsService().map(ToolSettingsService::getAllToolSettings).orElse(Map.of());
        List<ToolView> tools = new ArrayList<>();
        registry.source().toolNamesByGroup().forEach((group, names) -> names.forEach(name -> tools.add(
                view(registry, group, name, stored.getOrDefault(name, ToolSettings.none()).enabledOrDefault()))));
        for (ToolDefinition subAgentTool : SubAgentPlugin.catalogued()) {
            if (tools.stream().noneMatch(tool -> tool.name().equals(subAgentTool.name()))) {
                tools.add(new ToolView(subAgentTool.name(), SUB_AGENT_GROUP, null, subAgentTool.description(),
                        subAgentTool.parametersSchema(), null, true, null, null));
            }
        }
        tools.sort(CATALOG_ORDER);
        return tools;
    }

    public ToolView getTool(String name) {
        return getTools().stream().filter(tool -> tool.name().equals(name)).findFirst()
                .orElseThrow(() -> noSuchTool(name));
    }

    public ToolSettingsView getSettings(String name) {
        getTool(name);
        return ToolSettingsView.of(requiredSettingsService().getToolSettings(name));
    }

    public ToolSettingsView updateSettings(String name, ToolSettingsView settingsView) {
        getTool(name);
        requiredSettingsService().updateToolSettings(name, settingsView.toSettings());
        return getSettings(name);
    }

    /** Back to what the tool says about itself. */
    public void resetSettings(String name) {
        getTool(name);
        requiredSettingsService().updateToolSettings(name, ToolSettings.none());
    }

    /** Runs the tool once as the caller, outside of any chat. */
    public ToolTestResult test(String name, Map<String, Object> arguments) {
        runtime.accessGuard().require(AccessAction.MANAGE,
                AccessResource.Namespace.of(runtime.scope().namespace().value()));
        getTool(name);
        return new ToolTestRunner(registry()).run(runtime.scope().user(), ToolBinding.of(name),
                arguments == null ? Map.of() : arguments);
    }

    /** A switched-off tool is described by the registry beneath the namespace's settings, which still knows it. */
    private ToolView view(ToolRegistry registry, String group, String name, boolean enabled) {
        ToolDefinition definition = null;
        try {
            definition = (enabled ? registry : registry.source()).resolve(ToolRequest.of(ToolBinding.of(name)))
                    .map(tool -> tool.definition()).orElse(null);
        } catch (RuntimeException e) {
            log.debug("Tool '{}' could not be resolved for the catalog: {}", name, e.getMessage());
        }
        return new ToolView(name, group, registry.subgroup(name).orElse(null),
                definition == null ? null : definition.description(),
                definition == null ? null : definition.parametersSchema(),
                registry.overridesSchema(name).map(Schema::toMap).orElse(Map.of()),
                enabled, registry.unavailableBecause(name).orElse(null),
                registry.connectionSpec(name).map(ConnectionSpec::provider).orElse(null));
    }

    private ToolRegistry registry() {
        return runtime.get(ToolRegistry.class);
    }

    private Optional<ToolSettingsService> settingsService() {
        return runtime.find(ToolSettingsService.class);
    }

    private ToolSettingsService requiredSettingsService() {
        return settingsService().orElseThrow(() -> new NotConfiguredException("Storing tool settings"));
    }

    private static RequestRefusedException noSuchTool(String name) {
        return new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such tool: " + name);
    }
}
