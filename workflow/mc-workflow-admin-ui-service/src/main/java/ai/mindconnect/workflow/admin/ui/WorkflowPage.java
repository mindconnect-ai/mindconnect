package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.ui.diagram.WorkflowDiagramBuilder;

import java.util.List;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;

/** Workflow admin UI: one workflow's page, a header over the tabs editor, parameters, diagram and runs; the tabs are replaced as a whole so their counts stay right. */
final class WorkflowPage {

    private final WorkflowAdminService service;
    private final WorkflowAccessDialog accessDialog;

    WorkflowPage(WorkflowAdminService service, WorkflowAccessDialog accessDialog) {
        this.service = service;
        this.accessDialog = accessDialog;
    }

    UiPage render(String wf) {
        WorkflowData data = service.require(wf);
        UiList header = UiList.of("wf-view:" + wf + ":header", wf).icon("workflow");
        header.action(UiAction.secondary("back", "All workflows").icon("back")
                .onClick(UiTrigger.go(BASE)));
        header.action(UiAction.primary("run", "Run").icon("flash")
                .onClick(UiTrigger.go(BASE + "/" + wf + "/run")));
        if (accessDialog != null) {
            header.action(accessDialog.action(wf));
        }

        UiStack page = UiStack.of("wf-view:" + wf).child(header).child(tabs(wf, data, "editor"));
        return UiPage.of(BASE + "/" + wf, page);
    }

    UiSection tabs(String wf, WorkflowData data, String initialSection) {
        List<WorkflowInstanceSnapshot> runs = service.instancesOf(wf);
        String runsLabel = runs.isEmpty() ? "Runs" : "Runs (" + runs.size() + ")";
        int paramCount = data.getParams() == null || data.getParams().getProperties() == null
                ? 0 : data.getParams().getProperties().size();
        String paramsLabel = paramCount == 0 ? "Parameters" : "Parameters (" + paramCount + ")";
        UiSection tabSection = new UiSection();
        tabSection.setId("wf-tabs:" + wf);
        tabSection.section("editor", "Editor", new WorkflowUiBuilder(wf).render(data));
        tabSection.section("params", paramsLabel, WorkflowParameterTabComponent.render(wf, data));
        tabSection.section("diagram", "Diagram", new WorkflowDiagramBuilder().build(data));
        tabSection.section("runs", runsLabel, WorkflowRunHistoryComponent.render(wf, runs));
        tabSection.initialSection(initialSection);
        return tabSection;
    }
}
