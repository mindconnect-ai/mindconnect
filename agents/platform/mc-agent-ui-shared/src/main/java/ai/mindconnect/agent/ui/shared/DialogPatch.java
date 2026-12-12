package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiTrigger;

/**
 * Shared by chat and admin UI: opens a dialog over the page in place of one with the same id, and
 * closes it in the browser without a server call.
 */
public final class DialogPatch {

    private static final String DIALOG_CONTAINER_ID = "sui-dialogs";

    private DialogPatch() {
    }

    public static UiPatch open(String id, String title, UiNode body) {
        return open(dialog(id, title, body));
    }

    public static UiPatch openWide(String id, String title, UiNode body) {
        return open(dialog(id, title, body).withCssClass("sui-dialog--wide"));
    }

    public static UiPatch open(UiDialog dialogWithId) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(dialogWithId.getId()))
                .patch(UiPatch.Operation.append(DIALOG_CONTAINER_ID, dialogWithId));
    }

    public static UiTrigger close(String id) {
        return UiTrigger.patch(UiPatch.Operation.remove(id));
    }

    private static UiDialog dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return dialog;
    }
}
