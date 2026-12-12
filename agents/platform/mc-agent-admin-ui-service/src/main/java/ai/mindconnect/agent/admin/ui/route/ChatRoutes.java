package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.model.UiTrigger;

/**
 * Admin screens: the chat paths the admin screens open, kept in step with the chat UI module by a
 * test.
 */
public final class ChatRoutes {

    public static final String API = "/chat/api";
    public static final UiRoute START_SESSION = UiRoute.post(API + "/agents/{agentId}/sessions");
    public static final UiRoute SESSION = UiRoute.get(API + "/sessions/{sessionId}");

    private ChatRoutes() {
    }

    public static UiTrigger startSession(String agentId) {
        return START_SESSION.trigger(agentId);
    }

    public static UiTrigger session(String sessionId) {
        return SESSION.trigger(sessionId);
    }
}
