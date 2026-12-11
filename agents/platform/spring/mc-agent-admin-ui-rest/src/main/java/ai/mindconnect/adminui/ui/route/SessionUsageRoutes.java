package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/** The paths of the usage of a session and of an agent's sessions: the controller maps them, the screens call them. */
public final class SessionUsageRoutes {

    public static final String API = "/admin/api";
    public static final String SESSION_USAGE = "/sessions/{sessionId}/usage";
    public static final String AGENT_USAGE = "/agents/{id}/usage";

    private SessionUsageRoutes() {
    }

    /** The usage of a session, as a dialog of its own when {@code dialog}; {@link RoutePath#ROW_ID} for a table row. */
    public static UiTrigger sessionUsage(String sessionId, boolean dialog) {
        return UiTrigger.api("GET", API + "/sessions/" + segment(sessionId) + "/usage?dialog=" + dialog);
    }

    public static UiTrigger agentUsage(String agentId) {
        return UiTrigger.api("GET", API + "/agents/" + segment(agentId) + "/usage");
    }
}
