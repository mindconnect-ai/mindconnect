package ai.mindconnect.agent.chat.ui.tool;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

/** Chat UI Tools dialog: switches the tools and tool groups of the caller's own chat on and off. */
@UiEndpoint(name = "ChatTool", value = ChatToolUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatToolUiService {

    public static final String API = "/chat/api/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatToolChoice toolChoice;

    public ChatToolUiService(SessionOwnership ownership, ChatToolChoice toolChoice) {
        this.ownership = ownership;
        this.toolChoice = toolChoice;
    }

    @UiGet("/tools-dialog")
    public UiResponse toolsDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, toolChoice::toolsDialog);
    }

    @UiPost("/tools")
    public UiResponse setTool(String sessionId, @UiQuery(required = true) String tool,
                              @UiQuery(required = true) ToolState state, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> toolChoice.setTool(session, tool, state));
    }

    @UiPost("/tools/group")
    public UiResponse setToolGroup(String sessionId, @UiQuery(required = true) String group,
                                   @UiQuery(required = true) ToolState state, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> toolChoice.setToolGroup(session, group, state));
    }
}
