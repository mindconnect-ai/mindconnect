package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/**
 * Shared by the admin edit forms: optimistic locking through a hidden version field, and the toast
 * patches a refused save answers.
 */
public final class VersionedForm {

    public static final String FIELD = "version";

    private VersionedForm() {
    }

    public static Long version(FormBody body) {
        String raw = body.str(FIELD);
        if (raw == null || raw.isBlank()) return null;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static UiPatch refused(String what, String message) {
        return UiPatch.of().toast(UiToast.error(message).title(what + " not saved"));
    }

    public static UiPatch nameTaken(String what, String name) {
        return UiPatch.of().toast(UiToast.error("There is already " + (what.startsWith("A") ? "an " : "a ")
                + what.toLowerCase(java.util.Locale.ROOT)
                        + " named '" + name + "'. Choose another name, or edit that one.")
                .title(what + " not saved"));
    }

    public static UiPatch noModel(String what) {
        return UiPatch.of().toast(UiToast.error("Choose the LLM config the agent runs on: every agent names one.")
                .title(what + " not saved"));
    }

    public static UiPatch changedMeanwhile(String what) {
        return UiPatch.of().toast(UiToast.error(what + " was changed by someone else in the meantime — "
                + "your changes were not saved. Reload to see the current version.").title("Not saved"));
    }
}
