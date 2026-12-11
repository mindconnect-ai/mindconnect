package ai.mindconnect.adminui.ui.route;

/**
 * The paths of a session's Files dialog: the controller maps them. The dialog builds its own links, with the
 * session id as it is and the root and path form-encoded.
 */
public final class SessionFileRoutes {

    public static final String API = SessionRoutes.API + SessionRoutes.SESSION + "/files";
    public static final String FOLDER = "/folder";
    public static final String CONTENT = "/content";
    public static final String VIEW = "/view";
    public static final String SAVE = "/save";
    public static final String DELETE = "/delete";
    public static final String ZIP = "/zip";

    private SessionFileRoutes() {
    }
}
