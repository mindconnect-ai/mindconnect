package ai.mindconnect.adminui.ui;

import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Base of the admin pages: the full page on GET, and patches bundled from
 * component operations.
 */
public abstract class AdminPage {

    /** How a stored secret is shown: never — the masked form stands for "a value is set". */
    public static final String MASKED_VALUE = "••••••••";

    /** Render the full page (initial GET, after navigation). */
    public abstract UiPage render();

    /** Bundles component operations into one patch. */
    protected final UiPatch patch(UiPatch.Operation... ops) {
        var p = UiPatch.of();
        for (var op : ops) p.patch(op);
        return p;
    }
}
