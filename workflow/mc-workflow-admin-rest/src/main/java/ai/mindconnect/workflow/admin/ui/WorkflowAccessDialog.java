package ai.mindconnect.workflow.admin.ui;

/**
 * Where the host's UI opens the dialog of who may use a workflow. A bean of it exists only while a host
 * serves that dialog, so the workflow screens offer an "Access" button where there is one, without depending
 * on the module that serves it.
 *
 * @param path the dialog's path without the workflow: the workflow's id is appended as the last segment
 */
public record WorkflowAccessDialog(String path) {
}
