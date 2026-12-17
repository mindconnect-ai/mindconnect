package ai.mindconnect.agent.admin.ui.tool;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.admin.tool.ToolTestService;
import ai.mindconnect.agent.admin.ui.route.ToolCatalogRoutes;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.OverlayToolRegistry;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/** Tool catalog screen: every tool the runtime can provide, with its test and settings dialogs. */
@UiEndpoint(name = "ToolCatalog", value = "/admin/tools", routes = "ai.mindconnect.agent.admin.ui.route")
public class ToolCatalogUiService {

    private static final Logger log = LoggerFactory.getLogger(ToolCatalogUiService.class);
    private static final String NO_TOOL_SETTINGS = "This installation stores no tool settings.";

    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    private final ManagementRuntime runtime;
    private final ToolRegistry sourceRegistry;
    private final ObjectMapper json;

    public ToolCatalogUiService(ToolRegistry toolRegistry,
                                ToolTestService toolTestService,
                                ManagementRuntime runtime, JsonMapperFactory json) {
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.runtime = runtime;
        this.json = json.create();
        this.sourceRegistry = toolRegistry instanceof OverlayToolRegistry overlay
                ? overlay.source()
                : toolRegistry;
    }

    private List<UiAction> registerActions() {
        if (mcpRegistryAdmin().isEmpty()) {
            return List.of();
        }
        return List.of(UiAction.primary("register-mcp", "Register MCP Server").icon("plug")
                .dispatch("GET", "/mcp-gateway/new"));
    }

    @UiGet
    public UiPage list(@UiQuery String q) {
        var byName = new LinkedHashMap<String, ToolListPage.Entry>();

        Map<String, ToolSettings> stored = storedSettings();
        sourceRegistry.toolNamesByGroup().forEach((group, names) -> {
            for (String name : names) {
                boolean enabled = stored.getOrDefault(name, ToolSettings.none()).enabledOrDefault();
                byName.put(name, describe(group, name, enabled));
            }
        });

        for (var def : SubAgentPlugin.catalogued()) {
            byName.putIfAbsent(def.name(), entryFromDefinition(def));
        }

        List<ToolListPage.Entry> entries = new ArrayList<>(byName.values());
        if (q != null && !q.isBlank()) {
            String needle = q.toLowerCase();
            entries.removeIf(e -> !(e.name().toLowerCase().contains(needle)
                    || (e.description() != null && e.description().toLowerCase().contains(needle))));
        }
        entries.sort(Comparator.comparing(ToolListPage.Entry::group)
                .thenComparing(ToolListPage.Entry::subgroup,
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(ToolListPage.Entry::name));
        return new ToolListPage(entries, q, registerActions()).render();
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> raw) {
        return list(new FormBody(raw).str("q"));
    }

    @UiGet("/{name}/test")
    public UiPatch testDialog(String name) {
        return toolTestDialog(name, null, null);
    }

    @UiPost("/{name}/test")
    public UiPatch runTest(String name, Map<String, Object> raw) {
        String argsJson = new FormBody(raw).str("arguments");
        var binding = ToolBinding.of(name);
        ToolTestService.Result result = toolTestService.test(binding, argsJson);
        return toolTestDialog(name, argsJson, result);
    }

    @UiGet("/{name}/settings")
    public UiPatch settingsDialog(String name) {
        return settingsDialog(name, null);
    }

    @UiPost("/{name}/settings")
    public UiPatch saveSettings(String name, Map<String, Object> raw) {
        Optional<ToolSettingsService> toolSettingsService = toolSettingsService();
        if (toolSettingsService.isEmpty()) {
            return settingsDialog(name, NO_TOOL_SETTINGS);
        }
        FormBody body = new FormBody(raw);
        String description = body.str("description");
        boolean usersByDefault = ToolSettingsComponent.usersMayAdd(name, ToolSettings.none());
        boolean usersMayAdd = body.bool(ToolSettingsComponent.USERS_MAY_ADD, usersByDefault);
        ToolSettings settings = new ToolSettings(
                body.bool("enabled", true) ? null : Boolean.FALSE,
                description == null || description.isBlank() ? null : description.trim(),
                ToolSettingsComponent.parametersFrom(raw),
                usersMayAdd == usersByDefault ? null : usersMayAdd);
        try {
            toolSettingsService.get().updateToolSettings(name, settings);
        } catch (IllegalStateException e) {
            return settingsDialog(name, NO_TOOL_SETTINGS);
        }
        log.info("tool settings for '{}' saved by the admin UI", name);
        return settingsDialog(name, settings.isEmpty()
                ? "Saved — nothing deviates from the defaults any more."
                : "Saved.");
    }

    @UiDelete("/{name}/settings")
    public UiPatch resetSettings(String name) {
        try {
            toolSettingsService().ifPresent(service -> service.updateToolSettings(name, ToolSettings.none()));
        } catch (IllegalStateException e) {
            return settingsDialog(name, NO_TOOL_SETTINGS);
        }
        return settingsDialog(name, "Reset — the tool describes itself again.");
    }

    private UiPatch settingsDialog(String name, String message) {
        ToolSettings settings = toolSettingsService()
                .map(service -> service.getToolSettings(name))
                .orElseGet(ToolSettings::none);

        String sourceDescription = null;
        Map<String, String> sourceParameters = new LinkedHashMap<>();
        try {
            var resolved = sourceRegistry.resolve(ToolRequest.of(ToolBinding.of(name)));
            if (resolved.isPresent()) {
                ToolDefinition tool = resolved.get().definition();
                sourceDescription = tool.description();
                if (tool.parametersSchema().get("properties") instanceof Map<?, ?> properties) {
                    properties.forEach((parameter, definition) -> {
                        String text = definition instanceof Map<?, ?> fields
                                && fields.get("description") != null
                                ? String.valueOf(fields.get("description"))
                                : "";
                        sourceParameters.put(String.valueOf(parameter), text);
                    });
                }
            }
        } catch (RuntimeException e) {
            log.debug("Tool '{}' has no resolvable source for its settings dialog: {}",
                    name, e.getMessage());
        }

        var component = new ToolSettingsComponent(name, settings, sourceDescription,
                sourceParameters, message);
        return DialogPatch.open("tool-settings-dialog", component.title(), component.render());
    }

    private UiPatch toolTestDialog(String name, String previousJson, ToolTestService.Result result) {
        String formId = "tool-cat-test-" + name;
        return new ToolTestComponent(formId, ToolBinding.of(name), ToolCatalogRoutes.runTest(formId, name),
                toolRegistry, previousJson, result, json).dialog();
    }

    private static ToolListPage.Entry entryFromDefinition(ToolDefinition def) {
        return new ToolListPage.Entry("agents", null, def.name(), def.description(),
                def.parametersSchema(), null, true);
    }

    private ToolListPage.Entry describe(String group, String name, boolean enabled) {
        ToolBinding ref = ToolBinding.of(name);
        Object overrides = toolRegistry.overridesSchema(name).map(Schema::toMap).orElse(Map.of());
        String subgroup = toolRegistry.subgroup(name).orElse(null);
        try {
            ToolRegistry registry = enabled ? toolRegistry : sourceRegistry;
            var resolved = registry.resolve(ToolRequest.of(ref));
            if (resolved.isPresent()) {
                ToolDefinition tool = resolved.get().definition();
                return new ToolListPage.Entry(group, subgroup, name, tool.description(),
                        tool.parametersSchema(), overrides, enabled);
            }
        } catch (Exception e) {
            log.debug("Tool '{}' could not be resolved for catalog: {}", name, e.getMessage());
        }
        return new ToolListPage.Entry(group, subgroup, name, null, null, overrides, enabled);
    }

    private Map<String, ToolSettings> storedSettings() {
        return toolSettingsService().map(ToolSettingsService::getAllToolSettings).orElse(Map.of());
    }

    private Optional<McpRegistryAdmin> mcpRegistryAdmin() {
        return runtime.find(McpRegistryAdmin.class);
    }

    private Optional<ToolSettingsService> toolSettingsService() {
        return runtime.find(ToolSettingsService.class);
    }
}
