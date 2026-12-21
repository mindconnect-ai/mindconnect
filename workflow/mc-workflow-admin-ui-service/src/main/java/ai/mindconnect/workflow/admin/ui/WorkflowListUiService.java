package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Workflow admin UI: the endpoints that list, search, create and delete workflows and close the admin's dialog; a workflow's name is also its file and URL id, so it is kept tame and off the paths the screens claim. */
@UiEndpoint(name = "WorkflowList", value = WorkflowAdminAddress.BASE)
public class WorkflowListUiService {

    private static final Pattern WORKFLOW_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");
    private static final Set<String> RESERVED_NAMES = Set.of("new", "create", "search", "close-dialog");

    private final WorkflowAdminService service;
    private final WorkflowListPage listPage;
    private final WorkflowPage workflowPage;

    WorkflowListUiService(WorkflowAdminService service, WorkflowListPage listPage, WorkflowPage workflowPage) {
        this.service = service;
        this.listPage = listPage;
        this.workflowPage = workflowPage;
    }

    @UiGet
    public UiPage list(@UiQuery String q) {
        return listPage.render(q);
    }

    @UiPost("/search")
    public UiPage search(Map<String, Object> form) {
        Object q = form.get("q");
        return listPage.render(q == null ? null : String.valueOf(q));
    }

    @UiGet("/new")
    public UiPatch newWorkflowDialog() {
        return NewWorkflowDialogComponent.render(null);
    }

    @UiPost("/create")
    public UiResponse createWorkflow(Map<String, Object> form) {
        String name = String.valueOf(form.getOrDefault("name", "")).trim();
        String rejection = null;
        if (name.isBlank()) {
            rejection = "The workflow needs a name.";
        } else if (!WORKFLOW_NAME.matcher(name).matches()) {
            rejection = "Use letters, digits, dot, dash or underscore (starting with a letter or digit).";
        } else if (RESERVED_NAMES.contains(name)) {
            rejection = "'" + name + "' is a reserved name.";
        } else if (service.exists(name)) {
            rejection = "A workflow named '" + name + "' already exists.";
        }
        if (rejection != null) {
            return UiResponse.patch(NewWorkflowDialogComponent.render(name)
                    .toast(UiToast.error(rejection).title("Cannot create workflow")));
        }
        WorkflowData wf = new WorkflowData();
        wf.setName(name);
        service.save(name, wf);
        return UiResponse.page(workflowPage.render(name));
    }

    @UiPost("/{wf}/delete")
    public UiPage deleteWorkflow(String wf) {
        service.delete(wf);
        return listPage.render(null);
    }

    @UiPost("/close-dialog")
    public UiPatch closeDialog() {
        return WorkflowDialogComponent.close();
    }

    @UiPost("/{wf}/close-dialog")
    public UiPatch closeDialogOfWorkflow(String wf) {
        return WorkflowDialogComponent.close();
    }
}
