package ai.mindconnect.agent.chat.ui.directory;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

import java.util.Map;

/** Chat UI folder dialog: browses, creates, adds and removes the working directories of the caller's own chat. */
@UiEndpoint(name = "ChatDirectory", value = ChatDirectoryUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatDirectoryUiService {

    public static final String API = "/chat/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatDirectoryDialog directoryDialog;

    public ChatDirectoryUiService(SessionOwnership ownership, ChatDirectoryDialog directoryDialog) {
        this.ownership = ownership;
        this.directoryDialog = directoryDialog;
    }

    @UiGet("/directories-dialog")
    public UiResponse dialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, directoryDialog::dialog);
    }

    @UiGet("/directories")
    public UiResponse browseDirectories(String sessionId, @UiQuery String path, @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, session -> directoryDialog.browse(session, path));
    }

    @UiPost("/directories/go")
    public UiResponse goToDirectory(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return browseDirectories(sessionId, ChatDirectoryDialog.pathOf(raw), user);
    }

    @UiPost("/directories/use")
    public UiResponse useDirectory(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, session -> directoryDialog.use(session, raw));
    }

    @UiPost("/directories/create")
    public UiResponse createDirectory(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, session -> directoryDialog.create(session, raw));
    }

    @UiPost("/directories/add")
    public UiResponse addDirectory(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, session -> directoryDialog.add(session, raw));
    }

    @UiPost("/directories/remove")
    public UiResponse removeDirectory(String sessionId, @UiQuery(required = true) String path, @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, session -> directoryDialog.remove(session, path));
    }
}
