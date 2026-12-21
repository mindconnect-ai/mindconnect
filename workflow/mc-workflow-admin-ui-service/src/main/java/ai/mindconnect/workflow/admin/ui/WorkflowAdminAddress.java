package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiRoute;

/** Workflow admin UI: where the screens live and how a button's address to one of them is written, user-typed names escaped as one path segment. */
public final class WorkflowAdminAddress {

    public static final String BASE = "/workflow-admin";

    private static final UiRoute ONE_SEGMENT = UiRoute.get("/{segment}");

    private WorkflowAdminAddress() {
    }

    static String segment(String userTypedName) {
        return ONE_SEGMENT.url(userTypedName).substring(1);
    }

    static String workflowUrl(String wf) {
        return BASE + "/" + wf;
    }

    static String stepUrl(String wf, String ref, String op) {
        String base = BASE + "/" + wf + "/step/" + segment(ref);
        return op.isEmpty() ? base : base + "/" + op;
    }

    static String addUrl(String wf, String container) {
        return BASE + "/" + wf + "/add/" + segment(container);
    }

    static String instanceUrl(String wf, String instanceId, String op) {
        return BASE + "/" + wf + "/instance/" + segment(instanceId) + "/" + op;
    }

    static String runUrl(String wf, String runId, String op) {
        return BASE + "/" + wf + "/run/" + runId + "/" + op;
    }

    static String runStepUrl(String wf, String runId, int index, String op) {
        return BASE + "/" + wf + "/run/" + runId + "/step/" + index + "/" + op;
    }

    static String browseUrl(String wf, String param) {
        return BASE + "/" + wf + "/browse/" + segment(param);
    }

    static String browseUrl(String wf, String param, String dir) {
        return WorkflowRunFileRoutes.BROWSE.to(wf, param).query("dir", dir == null || dir.isEmpty() ? null : dir).url();
    }

    static String pickUrl(String wf, String param, String path) {
        return WorkflowRunFileRoutes.PICK.to(wf, param).query("path", path == null ? "" : path).url();
    }
}
