package ai.mindconnect.adminui.ui.route;

/**
 * The paths of the groups of a namespace on the namespaces screen: the controller maps them, the screen links
 * to them. {@code {id}} is the namespace.
 */
public final class NamespaceGroupRoutes {

    private static final String NAMESPACES = "/admin/api/namespaces";

    public static final String API = NAMESPACES + "/{id}/groups";
    public static final String NEW = "/new";
    public static final String GROUP = "/{group}";
    public static final String EDIT = GROUP + "/edit";
    public static final String CLOSE_DIALOG = "/dialog/close";

    private NamespaceGroupRoutes() {
    }

    /** Where the groups of {@code namespace} are: POST saves one. */
    public static String groups(String namespace) {
        return NAMESPACES + "/" + namespace + "/groups";
    }

    /** Where the group dialog's cancel posts. */
    public static String closeDialog(String namespace) {
        return groups(namespace) + CLOSE_DIALOG;
    }
}
