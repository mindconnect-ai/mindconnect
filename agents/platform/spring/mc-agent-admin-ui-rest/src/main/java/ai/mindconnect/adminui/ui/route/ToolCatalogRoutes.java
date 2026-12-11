package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

/** The paths of the tool catalog: the controller maps them, the screens' actions call them. */
public final class ToolCatalogRoutes {

    public static final String API = "/admin/api/tools";
    public static final String SEARCH = "/search";
    public static final String TEST = "/{name}/test";
    public static final String SETTINGS = "/{name}/settings";
    public static final String CLOSE_SETTINGS_DIALOG = "/settings-dialog/close";
    public static final String CLOSE_TEST_DIALOG = "/test-dialog/close";

    private ToolCatalogRoutes() {
    }

    public static UiTrigger closeTestDialog() {
        return UiTrigger.api("POST", API + CLOSE_TEST_DIALOG);
    }
}
