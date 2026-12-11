package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

/**
 * The paths of the access dialog of a definition and of the "Access" picker: the controller maps them, the
 * screens link to them. {@code kind} is agents, tools, mcp-servers, vector-stores or skills.
 */
public final class AccessRoutes {

    public static final String API = "/admin/api/access";
    public static final String DEFINITION = "/{kind}/{name}";
    public static final String WHO_FIELD = "/field";
    public static final String CLOSE_DIALOG = "/dialog/close";

    private AccessRoutes() {
    }

    /** Where the access of a definition is: GET opens its dialog, POST saves it. */
    public static String definition(String kind, String name) {
        return API + "/" + kind + "/" + name;
    }

    /** Where the dialog's cancel posts. */
    public static String closeDialog() {
        return API + CLOSE_DIALOG;
    }

    /** What the "Access" select of the form {@code formId} calls when it changes: the picker again. */
    public static UiTrigger whoField(String formId) {
        return UiTrigger.api("POST", API + WHO_FIELD, formId);
    }
}
