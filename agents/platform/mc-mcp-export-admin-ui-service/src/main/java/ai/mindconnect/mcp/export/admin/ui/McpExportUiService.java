package ai.mindconnect.mcp.export.admin.ui;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.port.in.McpExportAdmin;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPage;

/** MCP exports admin UI: the endpoints that list, make, change and delete the exports of the namespace. */
@UiEndpoint(name = "McpExport", value = McpExportListPage.BASE)
public class McpExportUiService {

    /** The one name the pattern allows and no export can have here: its page would be the empty form. */
    private static final String RESERVED_NAME = "new";

    private final McpExportAdmin admin;
    private final Supplier<Set<String>> toolNames;

    /** @param toolNames the names of the runtime's tools, asked when a form is shown */
    public McpExportUiService(McpExportAdmin admin, Supplier<Set<String>> toolNames) {
        this.admin = admin;
        this.toolNames = toolNames;
    }

    @UiGet
    public UiPage list() {
        return new McpExportListPage(admin.all()).render();
    }

    @UiGet("/new")
    public UiPage newExport() {
        return form(McpExportDraft.empty(), true, null);
    }

    @UiGet("/{name}")
    public UiResponse edit(String name) {
        return UiResponse.page(admin.find(name).map(export -> form(McpExportDraft.of(export), false, null)));
    }

    @UiPost("/api/save")
    public UiPage save(Map<String, Object> body) {
        McpExportDraft draft = draft(new FormBody(body).str("name"), body);
        if (RESERVED_NAME.equals(draft.name())) {
            return form(draft, true, "'" + RESERVED_NAME + "' is the address of this form; choose another name");
        }
        if (admin.find(draft.name()).isPresent()) {
            return form(draft, true, "An MCP export named '" + draft.name() + "' is there already");
        }
        return saved(draft, true);
    }

    /** The name comes with the address: the form of an export that is there does not send its fixed name. */
    @UiPost("/api/{name}/save")
    public UiPage saveExport(String name, Map<String, Object> body) {
        return saved(draft(name, body), false);
    }

    /** A field left empty may not be sent at all; the draft then holds what the empty form shows. */
    private static McpExportDraft draft(String name, Map<String, Object> body) {
        FormBody form = new FormBody(body);
        McpExportDraft empty = McpExportDraft.empty();
        return new McpExportDraft(Objects.requireNonNullElse(name, empty.name()),
                Objects.requireNonNullElse(form.str("description"), empty.description()), form.strList("tools"),
                Objects.requireNonNullElse(form.str("workspace"), empty.workspace()));
    }

    private UiPage saved(McpExportDraft draft, boolean isNew) {
        List<ToolBinding> stored = isNew ? List.of()
                : admin.find(draft.name()).map(McpExportDefinition::tools).orElse(List.of());
        try {
            admin.save(draft.toExport(stored));
            return list();
        } catch (IllegalArgumentException e) {
            return form(draft, isNew, e.getMessage());
        }
    }

    @UiDelete("/api/{name}")
    public UiPage delete(String name) {
        admin.delete(name);
        return list();
    }

    private UiPage form(McpExportDraft draft, boolean isNew, String error) {
        return new McpExportFormPage(draft, isNew, List.copyOf(toolNames.get()), error).render();
    }
}
