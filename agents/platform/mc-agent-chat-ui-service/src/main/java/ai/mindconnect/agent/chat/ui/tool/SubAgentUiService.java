package ai.mindconnect.agent.chat.ui.tool;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiBody;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

import java.util.Map;

/** Chat UI Sub-agents dialog: picks the agents the caller's own chat may delegate to and tries one out. */
@UiEndpoint(name = "SubAgent", value = SubAgentUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class SubAgentUiService {

    public static final String API = "/chat/api/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatToolChoice toolChoice;

    public SubAgentUiService(SessionOwnership ownership, ChatToolChoice toolChoice) {
        this.ownership = ownership;
        this.toolChoice = toolChoice;
    }

    @UiGet("/subagents-dialog")
    public UiResponse subAgentsDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, toolChoice::subAgentsDialog);
    }

    @UiPost("/subagents")
    public UiResponse setSubAgent(String sessionId, @UiQuery(required = true) String agent,
                                  @UiQuery(required = true) boolean on, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> toolChoice.setSubAgent(session, agent, on));
    }

    @UiGet("/subagents/test-dialog")
    public UiResponse subAgentTestDialog(String sessionId, @UiQuery(required = true) String agent,
                                         @UiValue UserId user) {
        return ownership.owned(SessionId.of(sessionId), user)
                .flatMap(session -> toolChoice.subAgentTestDialog(session.id(), agent))
                .map(UiResponse::patch)
                .orElseGet(UiResponse::notFound);
    }

    @UiPost("/subagents/test")
    public UiResponse testSubAgent(String sessionId, @UiQuery(required = true) String agent,
                                   @UiBody(required = false) Map<String, Object> raw, @UiValue UserId user) {
        String message = raw == null ? null : new FormBody(raw).str("message");
        return ownership.owned(SessionId.of(sessionId), user)
                .flatMap(session -> toolChoice.testSubAgent(session, agent, message))
                .map(UiResponse::patch)
                .orElseGet(UiResponse::notFound);
    }
}
