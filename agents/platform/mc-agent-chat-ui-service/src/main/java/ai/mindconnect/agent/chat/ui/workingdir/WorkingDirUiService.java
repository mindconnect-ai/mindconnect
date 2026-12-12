package ai.mindconnect.agent.chat.ui.workingdir;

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
@UiEndpoint(name = "WorkingDir", value = WorkingDirUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class WorkingDirUiService {

    public static final String API = "/chat/api/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatDirectoryChoice directoryChoice;

    public WorkingDirUiService(SessionOwnership ownership, ChatDirectoryChoice directoryChoice) {
        this.ownership = ownership;
        this.directoryChoice = directoryChoice;
    }

    @UiGet("/dirs-dialog")
    public UiResponse dirDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, directoryChoice::dialog);
    }

    @UiGet("/dirs")
    public UiResponse browseDirs(String sessionId, @UiQuery String path, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> directoryChoice.browse(session, path));
    }

    @UiPost("/dirs/go")
    public UiResponse goDir(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return browseDirs(sessionId, ChatDirectoryChoice.pathOf(raw), user);
    }

    @UiPost("/dirs/use")
    public UiResponse useDir(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> directoryChoice.use(session, raw));
    }

    @UiPost("/dirs/create")
    public UiResponse createDir(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> directoryChoice.create(session, raw));
    }

    @UiPost("/dirs/add")
    public UiResponse addDir(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> directoryChoice.add(session, raw));
    }

    @UiPost("/dirs/remove")
    public UiResponse removeDir(String sessionId, @UiQuery(required = true) String path, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> directoryChoice.remove(session, path));
    }
}
