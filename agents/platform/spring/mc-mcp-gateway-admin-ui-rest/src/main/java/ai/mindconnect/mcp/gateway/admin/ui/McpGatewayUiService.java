package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.in.McpCatalog;
import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * MCP gateway admin UI: the endpoints that list, register, test, refresh and delete MCP servers
 * and browse the catalog.
 */
@UiEndpoint(name = "McpGateway", value = McpServerListPage.BASE)
public class McpGatewayUiService {

    private static final Logger log = LoggerFactory.getLogger(McpGatewayUiService.class);

    private final McpRegistryAdmin admin;
    private final McpGateway gateway;
    private final McpCatalog catalogIfOffered;
    private final McpTargetForm mcpTargetForm;
    private final McpServerAccessDialog accessDialogIfServed;

    public McpGatewayUiService(McpRegistryAdmin admin, McpGateway gateway, McpCatalog catalogIfOffered,
                                  JsonMapperFactory json, McpServerAccessDialog accessDialogIfServed) {
        this.admin = admin;
        this.gateway = gateway;
        this.catalogIfOffered = catalogIfOffered;
        this.mcpTargetForm = new McpTargetForm(json);
        this.accessDialogIfServed = accessDialogIfServed;
    }

    @UiGet
    public UiPage page() {
        return list();
    }

    @UiGet("/api")
    public UiPage list() {
        return new McpServerListPage(admin.all(), gateway, catalogIfOffered != null, accessDialogIfServed).render();
    }

    @UiGet("/api/catalog")
    public UiPage catalog() {
        return catalogPage(null);
    }

    @UiGet("/catalog")
    public UiPage catalogScreen() {
        return catalogPage(null);
    }

    @UiPost("/api/catalog")
    public UiPage searchCatalog(Map<String, Object> body) {
        Object searchText = body.get("q");
        return catalogPage(searchText == null ? null : searchText.toString());
    }

    @UiGet("/api/catalog/{entryId}")
    public UiPage takeOver(String entryId) {
        if (catalogIfOffered == null) {
            return list();
        }
        Optional<McpCatalogEntry> found = catalogIfOffered.search(entryId, 50).stream()
                .filter(e -> e.id().equals(entryId))
                .findFirst();
        if (found.isEmpty()) {
            return catalogPage(entryId);
        }
        McpCatalogEntry entry = found.get();
        McpServerDraft draft = new McpServerDraft(entry.id(), entry.title(), entry.description(),
                true, ToolNamePrefix.suggest(entry.id(), entry.toolNames()),
                mcpTargetForm.toJson(entry.target()));
        return new McpServerFormPage(draft, true, null, null, entry, mcpTargetForm).render();
    }

    private UiPage catalogPage(String query) {
        List<McpCatalogEntry> results = catalogIfOffered == null ? List.of() : catalogIfOffered.search(query, 40);
        String name = catalogIfOffered == null ? "none" : catalogIfOffered.name();
        return new McpCatalogPage(name, query, results).render();
    }

    @UiGet("/api/new")
    public UiPage newServer() {
        return new McpServerFormPage(McpServerDraft.empty(mcpTargetForm), true, null, null, null, mcpTargetForm).render();
    }

    @UiGet("/new")
    public UiPage newServerScreen() {
        return newServer();
    }

    @UiGet("/{id}")
    public UiPage edit(String id) {
        return serverIdOrEmptyIfUnnamable(id).flatMap(admin::findById)
                .map(registration -> new McpServerFormPage(McpServerDraft.of(registration, mcpTargetForm), false, null, null, null,
                                admin.discovery(registration.id()), mcpTargetForm).render())
                .orElseGet(this::list);
    }

    private Optional<McpServerId> serverIdOrEmptyIfUnnamable(String value) {
        try {
            return Optional.of(McpServerId.of(value));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    @UiPost("/api/probe")
    public UiPatch probe(Map<String, Object> body) {
        return probeServer(null, body);
    }

    @UiPost("/api/{id}/probe")
    public UiPatch probeServer(String id, Map<String, Object> body) {
        Form form = new Form(body, id);
        try {
            McpProbeResult result = admin.probe(form.toRegistration());
            return form.formAgainWithProbeResult(result, null);
        } catch (IllegalArgumentException e) {
            return form.formAgainWithProbeResult(null, e.getMessage());
        }
    }

    @UiPost("/api/save")
    public UiPage save(Map<String, Object> body) {
        return saveServer(null, body);
    }

    @UiPost("/api/{id}/save")
    public UiPage saveServer(String id, Map<String, Object> body) {
        Form form = new Form(body, id);
        try {
            McpServerRegistration registration = form.toRegistration();
            admin.save(registration);
            log.info("MCP server '{}' registered via the admin UI", registration.id());
            return list();
        } catch (IllegalArgumentException e) {
            McpServerDraft draft = form.draftAsSubmitted();
            boolean isNew = form.isNew();
            return new McpServerFormPage(draft, isNew, null, e.getMessage(), null, mcpTargetForm).render();
        }
    }

    @UiPost("/api/{id}/refresh")
    public UiPage refresh(String id) {
        McpServerId server = McpServerId.of(id);
        admin.refresh(server);
        gateway.tools(server);
        return edit(id);
    }

    @UiDelete("/api/{id}")
    public UiPage delete(String id) {
        admin.delete(McpServerId.of(id));
        return list();
    }

    private final class Form {

        private final Map<String, Object> submittedFields;
        private final String idFromPath;
        private Optional<McpServerRegistration> storedLookedUpOnce;

        Form(Map<String, Object> submittedFields, String idFromPath) {
            this.submittedFields = submittedFields;
            this.idFromPath = idFromPath;
        }

        private Optional<McpServerRegistration> stored() {
            if (storedLookedUpOnce == null) {
                String submittedOrPathId = id();
                storedLookedUpOnce = serverIdOrEmptyIfUnnamable(submittedOrPathId).flatMap(admin::findById);
            }
            return storedLookedUpOnce;
        }

        boolean isNew() {
            return stored().isEmpty();
        }

        private String storedPrefixElseSubmitted() {
            return stored().map(McpServerRegistration::toolNamePrefix)
                    .orElseGet(() -> str("toolNamePrefix"));
        }

        McpServerDraft draftAsSubmitted() {
            return new McpServerDraft(id(), str("displayName"), str("description"),
                    bool("enabled"), storedPrefixElseSubmitted(), str("target"));
        }

        private String id() {
            return idFromPath != null && !idFromPath.isBlank() ? idFromPath : str("id");
        }

        McpServerRegistration toRegistration() {
            String id = id();
            if (id.isBlank()) {
                throw new IllegalArgumentException("Id is required.");
            }
            String submittedPrefix = str("toolNamePrefix");
            String storedPrefix = stored().map(McpServerRegistration::toolNamePrefix).orElse(null);
            if (storedPrefix != null && !submittedPrefix.isBlank()
                    && !submittedPrefix.equals(storedPrefix)) {
                throw new IllegalArgumentException(
                        "The tool name prefix is fixed after creation — agents bind the tool names "
                                + "it produces. It stays '" + storedPrefix + "'. Register a new server "
                                + "to use '" + submittedPrefix + "'.");
            }
            String prefix = storedPrefixElseSubmitted();
            if (prefix.isBlank()) {
                throw new IllegalArgumentException("Tool name prefix is required.");
            }
            McpTarget target = mcpTargetForm.fromJson(str("target"));
            return new McpServerRegistration(McpServerId.of(id), str("displayName"),
                    nullIfBlank(str("description")), bool("enabled"), prefix, target, null);
        }

        UiPatch formAgainWithProbeResult(McpProbeResult probe, String error) {
            McpServerDraft draft = draftAsSubmitted();
            return UiPatch.of().patch(UiPatch.Operation.replace(McpServerFormPage.PROBE_REPLACES_IN_PLACE_ID,
                    new McpServerFormPage(draft, isNew(), probe, error, null, mcpTargetForm).render().getNode()));
        }

        String str(String key) {
            Object value = submittedFields.get(key);
            return value == null ? "" : value.toString().trim();
        }

        private boolean bool(String key) {
            Object value = submittedFields.get(key);
            if (value instanceof Boolean b) return b;
            String text = str(key);
            return text.isEmpty() || "true".equalsIgnoreCase(text) || "on".equalsIgnoreCase(text);
        }

        private static String nullIfBlank(String value) {
            return value == null || value.isBlank() ? null : value;
        }
    }
}
