package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Base of the admin pages: the full page on GET, and patches bundled from
 * component operations.
 */
public abstract class AdminPage {

    /** Render the full page (initial GET, after navigation). */
    public abstract UiPage render();

    /** Bundles component operations into one patch. */
    protected final UiPatch patch(UiPatch.Operation... ops) {
        var p = UiPatch.of();
        for (var op : ops) p.patch(op);
        return p;
    }
}
