package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.ToolCatalogRoutes;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.adminui.service.ToolTestService;
import ai.mindconnect.adminui.ui.AdminLayoutFactory;
import ai.mindconnect.adminui.ui.component.ToolCatalogComponent;
import ai.mindconnect.adminui.ui.component.ToolCatalogTestComponent;
import ai.mindconnect.adminui.ui.component.ToolSettingsComponent;
import ai.mindconnect.adminui.ui.page.ToolListPage;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.service.OverlayToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Catalog of every tool the runtime can provide, so an operator can see what
 * is available without opening an agent.
 */
@RestController
@RequestMapping(ToolCatalogRoutes.API)
public class ToolCatalogUiController {

    private static final Logger log = LoggerFactory.getLogger(ToolCatalogUiController.class);

    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    private final AdminLayoutFactory layoutFactory;
    /** Present when this installation can administer MCP servers. */
    private final ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin;
    /** Present when tool settings can be stored; absent means the catalog is read-only. */
    private final ObjectProvider<ToolRepository> toolRepository;
    /**
     * The registry beneath the operator's decisions: what a tool would say
     * without an override, and the rows of switched-off tools, which the
     * effective view no longer has.
     */
    private final ToolRegistry sourceRegistry;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;

    public ToolCatalogUiController(ToolRegistry toolRegistry,
                                 ToolTestService toolTestService,
                                 AdminLayoutFactory layoutFactory,
                                 ObjectProvider<McpRegistryAdmin> mcpRegistryAdmin,
                                 ObjectProvider<ToolRepository> toolRepository,
                                 JsonMapperFactory json) {
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.layoutFactory = layoutFactory;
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
        if (mcpRegistryAdmin.getIfAvailable() == null) {
            return List.of();
        }
        return List.of(UiAction.primary("register-mcp", "Register MCP Server").icon("plug")
                .dispatch("GET", "/mcp-gateway/api/new"));
    }

    @GetMapping
    public UiPage list(@RequestParam(required = false) String q) {
        var byName = new java.util.LinkedHashMap<String, ToolCatalogComponent.Entry>();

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

    @PostMapping(ToolCatalogRoutes.SEARCH)
    public UiPage search(@RequestBody Map<String, Object> raw) {
        return list(new FormBody(raw).str("q"));
    }

    /** A patch over the catalog, so its expanded groups survive opening and closing the dialog. */
    @GetMapping(ToolCatalogRoutes.TEST)
    public ai.mindconnect.ui.model.UiPatch testDialog(@PathVariable String name) {
        return toolTestDialog(name, null, null);
    }

    @PostMapping(ToolCatalogRoutes.TEST)
    public ai.mindconnect.ui.model.UiPatch runTest(@PathVariable String name,
                                                   @RequestBody Map<String, Object> raw) {
        String argsJson = new FormBody(raw).str("arguments");
        var binding = ToolBinding.of(name);
        ToolTestService.Result result = toolTestService.test(binding, argsJson);
        return toolTestDialog(name, argsJson, result);
    }

    @GetMapping(ToolCatalogRoutes.SETTINGS)
    public ai.mindconnect.ui.model.UiPatch settingsDialog(@PathVariable String name) {
        return settingsDialog(name, null);
    }

    /**
     * An empty form is not an empty description — it means "inherit", so
     * blank fields become null and the entry disappears when nothing is left.
     */
    @PostMapping(ToolCatalogRoutes.SETTINGS)
    public ai.mindconnect.ui.model.UiPatch saveSettings(@PathVariable String name,
                                                        @RequestBody Map<String, Object> raw) {
        ToolRepository repository = toolRepository.getIfAvailable();
        if (repository == null) {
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
        repository.save(name, settings);
        log.info("tool settings for '{}' saved by the admin UI", name);
        return settingsDialog(name, settings.isEmpty()
                ? "Saved — nothing deviates from the defaults any more."
                : "Saved.");
    }

    @DeleteMapping(ToolCatalogRoutes.SETTINGS)
    public ai.mindconnect.ui.model.UiPatch resetSettings(@PathVariable String name) {
        ToolRepository repository = toolRepository.getIfAvailable();
        if (repository != null) {
            repository.delete(name);
        }
        return settingsDialog(name, "Reset — the tool describes itself again.");
    }

    @PostMapping(ToolCatalogRoutes.CLOSE_SETTINGS_DIALOG)
    public ai.mindconnect.ui.model.UiPatch closeSettingsDialog() {
        return ai.mindconnect.ui.model.UiPatch.of()
                .patch(ai.mindconnect.ui.model.UiPatch.Operation.remove("tool-settings-dialog"));
    }

    private ai.mindconnect.ui.model.UiPatch settingsDialog(String name, String message) {
        ToolRepository repository = toolRepository.getIfAvailable();
        ToolSettings settings = repository == null
                ? ToolSettings.none()
                : repository.getSettings(name);

        // The source's own text, not the effective one: the dialog shows it
        // to compare against the override.
        String sourceDescription = null;
        Map<String, String> sourceParameters = new java.util.LinkedHashMap<>();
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
        return ai.mindconnect.ui.model.UiPatch.of()
                .patch(ai.mindconnect.ui.model.UiPatch.Operation.remove("tool-settings-dialog"))
                .patch(ai.mindconnect.ui.model.UiPatch.Operation.append("sui-dialogs", dialog));
    }

    /** Backs the Close button of both tool-test dialogs (catalog and agent tools). */
    @PostMapping(ToolCatalogRoutes.CLOSE_TEST_DIALOG)
    public ai.mindconnect.ui.model.UiPatch closeTestDialog() {
        return ai.mindconnect.ui.model.UiPatch.of()
                .patch(ai.mindconnect.ui.model.UiPatch.Operation.remove("tool-test-dialog"));
    }

    private ai.mindconnect.ui.model.UiPatch toolTestDialog(String name, String previousJson,
                                                           ToolTestService.Result result) {
        var component = new ToolCatalogTestComponent(
                name, toolRegistry, previousJson, result, json);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId("tool-test-dialog");
        return ai.mindconnect.ui.model.UiPatch.of()
                .patch(ai.mindconnect.ui.model.UiPatch.Operation.remove("tool-test-dialog"))
                .patch(ai.mindconnect.ui.model.UiPatch.Operation.append("sui-dialogs", dialog));
    }

    private ToolCatalogComponent.Entry entryFromDefinition(
            ai.mindconnect.agent.loop.domain.ToolDefinition def) {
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
        ToolRepository repository = toolRepository.getIfAvailable();
        return repository == null ? Map.of() : repository.getAllSettings();
    }
}
