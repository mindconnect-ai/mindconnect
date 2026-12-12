package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.agent.admin.ui.route.RoutePath.segment;

/**
 * The paths of the chat the admin screens open. The chat controller lives in the chat UI module, which cannot
 * know these constants, so a test keeps the two in step.
 */
public final class ChatRoutes {

    public static final String API = "/chat/api";

    private ChatRoutes() {
    }

    /** Starts a session on the agent and opens the chat. */
    public static UiTrigger startSession(String agentId) {
        return UiTrigger.api("POST", API + "/agents/" + segment(agentId) + "/sessions");
    }

    /** Opens a session in the chat; {@link RoutePath#ROW_ID} for the session of a table row. */
    public static UiTrigger session(String sessionId) {
        return UiTrigger.api("GET", API + "/sessions/" + segment(sessionId));
    }
}
