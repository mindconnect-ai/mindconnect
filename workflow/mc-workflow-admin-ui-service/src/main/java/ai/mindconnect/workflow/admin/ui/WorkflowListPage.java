package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiColumn;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;

import java.util.Map;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;

/** Workflow admin UI: the list of stored workflows with its search field; the name is the way in, as in the agent list. */
final class WorkflowListPage {

    private final WorkflowAdminService service;
    private final WorkflowAccessDialog accessDialog;

    WorkflowListPage(WorkflowAdminService service, WorkflowAccessDialog accessDialog) {
        this.service = service;
        this.accessDialog = accessDialog;
    }

    UiPage render(String q) {
        UiTable table = UiTable.of("wf-table", "Workflows")
                .icon("branch")
                .action(UiAction.primary("new", "New Workflow").icon("add")
                        .dispatch("GET", BASE + "/new"))
                .column(UiColumn.of("id", "Workflow").asSortable()
                        .withCellTemplate(UiLink.of("wf-open", BASE + "/{id}", "{id}")))
                .column(UiColumn.number("steps", "Steps"))
                .rowAction(UiAction.primary("run", "Run").icon("flash")
                        .onClick(UiTrigger.go(BASE + "/{id}/run")));
        if (accessDialog != null) {
            table.rowAction(accessDialog.action("{id}"));
        }
        table.rowAction(UiAction.danger("delete", "Delete").icon("delete")
                .confirm("Delete this workflow?")
                .dispatch("POST", BASE + "/{id}/delete"));

        for (var info : service.list(q)) {
            table.row(Map.of("id", info.id(), "name", info.name(), "steps", info.steps()));
        }

        String searchFormId = "wf-search";
        UiForm search = UiForm.of(searchFormId, null);
        search.field(UiField.text("q", "", q)
                .asEditable()
                .icon("search")
                .placeholder("Search id or name…")
                .onChange(UiTrigger.api("POST", BASE + "/search", searchFormId)));
        table.headerExtra(search);

        return UiPage.of(BASE, table);
    }
}
