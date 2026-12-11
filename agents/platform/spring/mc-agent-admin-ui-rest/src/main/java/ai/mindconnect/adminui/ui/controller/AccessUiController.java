package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Who may use a definition of the request's namespace, as a dialog of its own — for the tools, vector stores,
 * LLM configs of the application's configuration and workflows, whose screens have no edit form to carry the
 * field — and the picker the "Access" field of every form asks for again when it changes. {@code kind} is
 * agents, tools, mcp-servers, vector-stores, skills, llm-configs or workflows. The MCP servers' and the
 * workflows' screens, modules of their own, learn from {@link #mcpServerAccessDialog()} and
 * {@link #workflowAccessDialog()} that the dialog is here.
 */
@RestController
@RequestMapping("/admin/api/access")
public class AccessUiController {

    static final String DIALOG_ID = "access-dialog";
    static final String FORM_ID = "access-form";
    private static final String API = "/admin/api/access";

    private final DefinitionAccess access;

    AccessUiController(DefinitionAccess access) {
        this.access = access;
    }

    /** Tells the MCP servers' screen to offer the dialog, and where it opens. */
    @Bean
    static McpServerAccessDialog mcpServerAccessDialog() {
        return new McpServerAccessDialog(API + "/mcp-servers");
    }

    /** Tells the workflows' screens to offer the dialog, and where it opens. */
    @Bean
    static WorkflowAccessDialog workflowAccessDialog() {
        return new WorkflowAccessDialog(API + "/workflows");
    }

    @GetMapping("/{kind}/{name}")
    public UiPatch dialog(@PathVariable("kind") String kind, @PathVariable("name") String name) {
        AccessResource what = DefinitionAccess.resource(kind, name);
        List<UiField> fields = access.fields(what, FORM_ID);
        if (fields.isEmpty()) {
            return refused();
        }
        UiForm form = UiForm.of(FORM_ID, null);
        fields.forEach(form::field);
        form.action(UiAction.primary(FORM_ID + "-save", "Save").icon("save")
                        .dispatch("POST", API + "/" + kind + "/" + name, FORM_ID))
                .action(UiAction.secondary(FORM_ID + "-cancel", "Cancel").dispatch("POST", API + "/dialog/close"));
        UiDialog dialog = UiDialog.of("Access to " + name, null, form);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    @PostMapping("/{kind}/{name}")
    public UiPatch save(@PathVariable("kind") String kind, @PathVariable("name") String name,
                        @RequestBody Map<String, Object> raw) {
        FormBody body = new FormBody(raw);
        try {
            access.save(DefinitionAccess.resource(kind, name), body);
        } catch (AccessDeniedException e) {
            return refused();
        } catch (IllegalArgumentException e) {
            return UiPatch.of().toast(UiToast.error(e.getMessage()).title("Not saved"));
        }
        String said = DefinitionAccess.SELECTED.equals(body.str(DefinitionAccess.MODE))
                ? name + " is for the groups and people picked, and the managers."
                : name + " is open to everyone in the namespace.";
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID)).toast(UiToast.success(said).title("Access saved"));
    }

    /** The picker of the form that posted, shown or hidden as its "Access" select now says. */
    @PostMapping("/field")
    public UiPatch whoField(@RequestBody Map<String, Object> raw) {
        try {
            return UiPatch.of().patch(UiPatch.Operation.replace(DefinitionAccess.WHO,
                    access.whoField(new FormBody(raw))));
        } catch (AccessDeniedException e) {
            return refused();
        }
    }

    @PostMapping("/dialog/close")
    public UiPatch closeDialog() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    private static UiPatch refused() {
        return UiPatch.of().toast(UiToast.error("Only a manager of the namespace decides who may use it.")
                .title("Not yours to configure"));
    }
}
