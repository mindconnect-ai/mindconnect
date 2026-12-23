package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;

/**
 * Where the host's UI opens the dialog of who may use a workflow. A host hands one in only while it
 * serves that dialog, so the workflow screens offer an "Access" button where there is one, without depending
 * on the module that serves it.
 *
 * @param path the dialog's path without the workflow: the workflow's id is appended as the last segment
 */
public record WorkflowAccessDialog(String path) {

    /** Opens who may use the workflow: in a chat its tool {@code workflow_<id>}; starting it in the admin stays the admins'. */
    UiAction action(String wf) {
        return UiAction.secondary("access", "Access").icon("lock").dispatch("GET", path + "/" + wf);
    }
}
