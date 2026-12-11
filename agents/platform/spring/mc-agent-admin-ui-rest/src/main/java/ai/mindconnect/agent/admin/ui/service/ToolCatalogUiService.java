package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.service.ToolTestService;
import ai.mindconnect.agent.admin.ui.component.ToolCatalogComponent;
import ai.mindconnect.agent.admin.ui.component.ToolCatalogTestComponent;
import ai.mindconnect.agent.admin.ui.component.ToolSettingsComponent;
import ai.mindconnect.agent.admin.ui.page.ToolListPage;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.service.OverlayToolRegistry;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Catalog of every tool the runtime can provide, so an operator can see what
 * is available without opening an agent; its test and settings dialogs.
 */
@UiEndpoint(name = "ToolCatalog", value = "/admin/api/tools", routes = "ai.mindconnect.agent.admin.ui.route")
public class ToolCatalogUiService {

    private static final Logger log = LoggerFactory.getLogger(ToolCatalogUiService.class);

    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    /** Present when this installation can administer MCP servers. */
    private final Supplier<Optional<McpRegistryAdmin>> mcpRegistryAdmin;
    /** Present when tool settings can be stored; absent means the catalog is read-only. */
    private final Supplier<Optional<ToolRepository>> toolRepository;
    /**
     * The registry beneath the operator's decisions: what a tool would say
     * without an override, and the rows of switched-off tools, which the
     * effective view no longer has.
     */
    private final ToolRegistry sourceRegistry;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;

    public ToolCatalogUiService(ToolRegistry toolRegistry,
                                ToolTestService toolTestService,
                                Supplier<Optional<McpRegistryAdmin>> mcpRegistryAdmin,
                                Supplier<Optional<ToolRepository>> toolRepository,
                                JsonMapperFactory json) {
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.mcpRegistryAdmin = mcpRegistryAdmin;
        this.toolRepository = toolRepository;
        this.json = json.create();
        this.sourceRegistry = toolRegistry instanceof OverlayToolRegistry overlay
                ? overlay.source()
                : toolRegistry;
    }

    /**
     * Ways to add to the catalog, offered where an operator looks at it.
     * Most tools arrive with a module on the classpath and cannot be added
     * from here at all; an MCP server can, so that one gets a button — but
     * only where a gateway exists to register it with.
     */
    private List<UiAction> registerActions() {
        if (mcpRegistryAdmin.get().isEmpty()) {
            return List.of();
        }
        return List.of(UiAction.primary("register-mcp", "Register MCP Server").icon("plug")
                .dispatch("GET", "/mcp-gateway/api/new"));
    }

    @UiGet
    public UiPage list(@UiQuery String q) {
        var byName = new LinkedHashMap<String, ToolCatalogComponent.Entry>();

        // Every tool that exists, switched off ones too: the Settings dialog
        // hangs off a row, so a disabled tool needs one to be switched back on.
        Map<String, ToolSettings> stored = storedSettings();
        sourceRegistry.toolNamesByGroup().forEach((group, names) -> {
            for (String name : names) {
                boolean enabled = stored.getOrDefault(name, ToolSettings.none()).enabledOrDefault();
                byName.put(name, describe(group, name, enabled));
            }
        });

        // The sub-agent plugin's tools have no ToolFactory, so their schema
        // lives in the plugin, not the registry; a registry entry would win.
        for (var def : SubAgentPlugin.catalogued()) {
            byName.putIfAbsent(def.name(), entryFromDefinition(def));
        }

        List<ToolCatalogComponent.Entry> entries = new ArrayList<>(byName.values());
        if (q != null && !q.isBlank()) {
            String needle = q.toLowerCase();
            entries.removeIf(e -> !(e.name().toLowerCase().contains(needle)
                    || (e.description() != null && e.description().toLowerCase().contains(needle))));
        }
        // Subgroup nulls first, so tools without a source stay at the top of
        // their group rather than after the collapsible sections.
        entries.sort(Comparator.comparing(ToolCatalogComponent.Entry::group)
                .thenComparing(ToolCatalogComponent.Entry::subgroup,
                        Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(ToolCatalogComponent.Entry::name));
        return new ToolListPage(entries, q, registerActions()).render();
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> raw) {
        return list(new FormBody(raw).str("q"));
    }

    /** A patch over the catalog, so its expanded groups survive opening and closing the dialog. */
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

    /**
     * An empty form is not an empty description — it means "inherit", so
     * blank fields become null and the entry disappears when nothing is left.
     */
    @UiPost("/{name}/settings")
    public UiPatch saveSettings(String name, Map<String, Object> raw) {
        Optional<ToolRepository> repository = toolRepository.get();
        if (repository.isEmpty()) {
            return settingsDialog(name, "This installation stores no tool settings.");
        }
        FormBody body = new FormBody(raw);
        String description = body.str("description");
        // Saving is a replacement of what the form carried, so the dialog
        // renders a field for every parameter that has something stored.
        // Like "enabled", stored only where it differs from the default, so a later default still reaches it.
        boolean usersByDefault = ToolSettingsComponent.usersMayAdd(name, ToolSettings.none());
        boolean usersMayAdd = body.bool(ToolSettingsComponent.USERS_MAY_ADD, usersByDefault);
        ToolSettings settings = new ToolSettings(
                body.bool("enabled", true) ? null : Boolean.FALSE,   // enabled is the default; store only "off"
                description == null || description.isBlank() ? null : description.trim(),
                ToolSettingsComponent.parametersFrom(raw),
                usersMayAdd == usersByDefault ? null : usersMayAdd);
        repository.get().save(name, settings);
        log.info("tool settings for '{}' saved by the admin UI", name);
        return settingsDialog(name, settings.isEmpty()
                ? "Saved — nothing deviates from the defaults any more."
                : "Saved.");
    }

    @UiDelete("/{name}/settings")
    public UiPatch resetSettings(String name) {
        toolRepository.get().ifPresent(repository -> repository.delete(name));
        return settingsDialog(name, "Reset — the tool describes itself again.");
    }

    @UiPost("/settings-dialog/close")
    public UiPatch closeSettingsDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove("tool-settings-dialog"));
    }

    private UiPatch settingsDialog(String name, String message) {
        ToolSettings settings = toolRepository.get()
                .map(repository -> repository.getSettings(name))
                .orElseGet(ToolSettings::none);

        // The source's own text, not the effective one: the dialog shows it
        // to compare against the override.
        String sourceDescription = null;
        Map<String, String> sourceParameters = new LinkedHashMap<>();
        try {
            var resolved = sourceRegistry.resolve(ToolBinding.of(name), Optional.empty());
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
            // A tool whose source cannot be built still has settings worth
            // editing — switching it off may be why the operator came.
            log.debug("Tool '{}' has no resolvable source for its settings dialog: {}",
                    name, e.getMessage());
        }

        var component = new ToolSettingsComponent(name, settings, sourceDescription,
                sourceParameters, message);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId("tool-settings-dialog");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("tool-settings-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    /** Backs the Close button of both tool-test dialogs (catalog and agent tools). */
    @UiPost("/test-dialog/close")
    public UiPatch closeTestDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove("tool-test-dialog"));
    }

    private UiPatch toolTestDialog(String name, String previousJson, ToolTestService.Result result) {
        var component = new ToolCatalogTestComponent(name, toolRegistry, previousJson, result, json);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId("tool-test-dialog");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("tool-test-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    private static ToolCatalogComponent.Entry entryFromDefinition(ToolDefinition def) {
        return new ToolCatalogComponent.Entry("agents", null, def.name(), def.description(),
                def.parametersSchema(), null, true);
    }

    /** A tool that cannot resolve (its dependencies are unavailable) still gets a row, without schema details. */
    private ToolCatalogComponent.Entry describe(String group, String name, boolean enabled) {
        ToolBinding ref = ToolBinding.of(name);
        Object overrides = toolRegistry.overridesSchema(name);
        String subgroup = toolRegistry.subgroupOf(name);
        try {
            // A switched-off tool has no effective form, so it is shown as its
            // source defines it.
            ToolRegistry registry = enabled ? toolRegistry : sourceRegistry;
            var resolved = registry.resolve(ref, Optional.empty());
            if (resolved.isPresent()) {
                ToolDefinition tool = resolved.get().definition();
                return new ToolCatalogComponent.Entry(group, subgroup, name, tool.description(),
                        tool.parametersSchema(), overrides, enabled);
            }
        } catch (Exception e) {
            log.debug("Tool '{}' could not be resolved for catalog: {}", name, e.getMessage());
        }
        return new ToolCatalogComponent.Entry(group, subgroup, name, null, null, overrides, enabled);
    }

    /** Read in one go: the settings are one document, not one per tool. */
    private Map<String, ToolSettings> storedSettings() {
        return toolRepository.get().map(ToolRepository::getAllSettings).orElse(Map.of());
    }
}
