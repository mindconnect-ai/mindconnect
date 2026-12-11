package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

/** The paths of the admin's memory screen: the controller maps them, the screens call them. */
public final class MemoryAdminRoutes {

    public static final String PAGE = "/admin/memories";
    public static final String API = "/admin/api/memories";
    public static final String SEARCH = "/search";
    /** An entry, by the id of its table row. */
    public static final String ROW = "/{row}";

    private MemoryAdminRoutes() {
    }

    /** The filter of the list, with the form {@code formId} as the body. */
    public static UiTrigger search(String formId) {
        return UiTrigger.api("POST", API + SEARCH, formId);
    }
}
