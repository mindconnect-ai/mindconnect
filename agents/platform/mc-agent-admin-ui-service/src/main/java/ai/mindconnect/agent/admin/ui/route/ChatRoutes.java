package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.agent.admin.ui.route.RoutePath.segment;

/**
 * Admin screens: the chat paths the admin screens open, kept in step with the chat UI module by a
 * test.
 */
public final class ChatRoutes {

    public static final String API = "/chat/api";

    private ChatRoutes() {
    }

    public static UiTrigger startSession(String agentId) {
        return UiTrigger.api("POST", API + "/agents/" + segment(agentId) + "/sessions");
    }

    public static UiTrigger session(String sessionId) {
        return UiTrigger.api("GET", API + "/sessions/" + segment(sessionId));
    }
}
