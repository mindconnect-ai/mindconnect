package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;

/** Workflow admin UI: the admin's single dialog as a patch; opening one first removes the previous, so modals never stack. */
final class WorkflowDialogComponent {

    private static final String DIALOG_HOST = "sui-dialogs";
    private static final String DIALOG_ID = "wf-dialog";

    private WorkflowDialogComponent() {
    }

    static UiPatch open(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append(DIALOG_HOST, dialog));
    }

    static UiPatch close() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }
}
