package ai.mindconnect.agent.api.service.workspace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;

/**
 * The files a session works on: its working directory, its additional directories and its own directory, or the
 * workspace an environment server keeps for it. They are the files the agent's tools write, so only who may
 * write to the session reaches them, and no path leaves the session's roots.
 */
public final class SessionWorkspaceApiService {

    private final ManagementRuntime runtime;

    public SessionWorkspaceApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** The directories the session's files lie under, as {@code root} names them. */
    public List<String> getRoots(SessionId sessionId) {
        return browser(sessionId).roots().stream().map(Path::toString).toList();
    }

    public WorkspaceListingView list(SessionId sessionId, String root, String path) {
        return browser(sessionId).list(root, path).map(WorkspaceListingView::of)
                .orElseThrow(() -> notFound("directory", path));
    }

    public SessionFileBrowser.Content open(SessionId sessionId, String root, String path) {
        try {
            return browser(sessionId).open(root, path).orElseThrow(() -> notFound("file", path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Replaces the text of a file that is there; the browser refuses a text beyond what it lets a person edit. */
    public SessionFileBrowser.Entry write(SessionId sessionId, String root, String path, String text) {
        try {
            return browser(sessionId).write(root, path, text == null ? "" : text)
                    .orElseThrow(() -> notFound("file", path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void delete(SessionId sessionId, String root, String path) {
        try {
            if (!browser(sessionId).delete(root, path)) {
                throw notFound("file", path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The directory at {@code path} as a zip; {@code tooLarge} when it holds more than an archive may. */
    public SessionFileBrowser.Archive archive(SessionId sessionId, String root, String path) {
        return browser(sessionId).archive(root, path).orElseThrow(() -> notFound("directory", path));
    }

    private SessionFileBrowser browser(SessionId sessionId) {
        UserId caller = runtime.scope().user();
        ManagedSession session = runtime.sessionManagement().findSession(sessionId)
                .filter(found -> runtime.accessGuard().allows(caller, AccessAction.WRITE,
                        AccessResource.Session.of(found.id(), found.userId())))
                .orElseThrow(RequestRefusedException::noSuchSession);
        Optional<WorkspaceProvider> elsewhere = runtime.find(WorkspaceProvider.class);
        if (elsewhere.isEmpty()) {
            return runtime.find(UserHome.class).map(home -> SessionFileBrowser.of(session, home))
                    .orElseGet(() -> new SessionFileBrowser(directoriesOf(session), Map.of()));
        }
        var files = elsewhere.get().files(new ToolCallScope(Optional.ofNullable(session.userId()),
                Optional.of(sessionId), session.agentId(), Optional.of(session.parentId().orElse(sessionId)),
                session.directories()), ToolBinding.of("file_read"));
        return new SessionFileBrowser(List.of(), Map.of(files.roots().base().toString(), files));
    }

    /** Where users have no homes, a session has no directory of its own beside the ones it was given. */
    private static List<Path> directoriesOf(ManagedSession session) {
        List<Path> directories = new ArrayList<>();
        session.directories().workingDirectory().ifPresent(directories::add);
        directories.addAll(session.directories().additionalDirectories());
        return directories;
    }

    private static RequestRefusedException notFound(String what, String path) {
        return new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                "The session has no " + what + " " + path);
    }
}
