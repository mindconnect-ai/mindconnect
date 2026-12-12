package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiTrigger;

/**
 * Opens a dialog over the page, in place of one with the same id, and closes
 * it again in the browser without a server call.
 */
public final class DialogPatch {

    private static final String DIALOGS = "sui-dialogs";

    private DialogPatch() {
    }

    public static UiPatch open(String id, String title, UiNode body) {
        return open(dialog(id, title, body));
    }

    public static UiPatch openWide(String id, String title, UiNode body) {
        return open(dialog(id, title, body).withCssClass("sui-dialog--wide"));
    }

    /** {@code dialog} must carry its id. */
    public static UiPatch open(UiDialog dialog) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(dialog.getId()))
                .patch(UiPatch.Operation.append(DIALOGS, dialog));
    }

    /** The trigger of a Close or Cancel button: removes the dialog in the browser. */
    public static UiTrigger close(String id) {
        return UiTrigger.patch(UiPatch.Operation.remove(id));
    }

    private static UiDialog dialog(String id, String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(id);
        return dialog;
    }
}
