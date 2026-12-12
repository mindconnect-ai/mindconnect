package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.model.UiTrigger;

/** The chat's routes another UI opens a chat with, without the chat UI: kept in step with the chat by a test. */
public final class ChatRoutes {

    public static final UiRoute START_SESSION = UiRoute.post("/chat/api/agents/{agentId}/sessions");
    public static final UiRoute GET_SESSION = UiRoute.get("/chat/api/sessions/{sessionId}");

    private ChatRoutes() {
    }

    public static UiTrigger startSession(String agentId) {
        return START_SESSION.to(agentId).trigger();
    }

    public static UiTrigger getSessionRow() {
        return GET_SESSION.to(UiRoute.ROW_ID).trigger();
    }
}
