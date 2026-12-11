package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/**
 * The paths of a session's memory, traces and todos on the admin screens: the controller maps them, the screens'
 * actions call them. {@link RoutePath#ROW_ID} for the trace of a table row.
 */
public final class SessionRoutes {

    public static final String API = "/admin/api";
    public static final String SESSION = "/sessions/{sessionId}";
    public static final String MEMORY = SESSION + "/memory";
    public static final String COMPRESS_MEMORY = MEMORY + "/compress";
    public static final String TRACES = SESSION + "/traces";
    public static final String TRACES_TABLE = TRACES + "/table";
    public static final String SEARCH_TRACES = TRACES + "/search";
    public static final String TRACE = TRACES + "/{traceId}";
    public static final String TODOS = SESSION + "/todos";

    private SessionRoutes() {
    }

    public static UiTrigger trace(String sessionId, String traceId) {
        return UiTrigger.api("GET", traces(sessionId) + "/" + segment(traceId));
    }

    /** The search of the traces table, with the form {@code formId} as the body. */
    public static UiTrigger searchTraces(String sessionId, String formId) {
        return UiTrigger.api("POST", traces(sessionId) + "/search", formId);
    }

    private static String traces(String sessionId) {
        return API + "/sessions/" + segment(sessionId) + "/traces";
    }
}
