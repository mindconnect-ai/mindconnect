package ai.mindconnect.agent.admin.ui.session;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.ui.shared.DirectoryLabel;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPath;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/**
 * Session Files dialog: browses the session's directories and views, downloads, edits, zips or
 * deletes their files, for the session's owner only.
 */
@UiEndpoint(name = "SessionFile", value = SessionFileUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionFileUiService {

    public static final String API = "/admin/sessions/{sessionId}/files";

    public static final String ZIP_TOO_LARGE = "The folder is too large to download as a zip "
            + "(at most " + SessionFileBrowser.MAX_ARCHIVE_FILES + " files and "
            + SessionFileListPage.humanSize(SessionFileBrowser.MAX_ARCHIVE_BYTES) + ").";

    private static final String OCTET_STREAM = "application/octet-stream";

    private static final Map<String, String> VIEW_TYPE_BY_EXTENSION = viewable();

    private static Map<String, String> viewable() {
        Map<String, String> viewable = new HashMap<>();
        for (String ext : List.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "pdf", "json")) {
            viewable.put(ext, ContentPart.mediaTypeOf(Path.of("file." + ext)));
        }
        for (String ext : List.of("csv", "tsv", "md", "txt")) {
            viewable.put(ext, ContentPart.mediaTypeOf(Path.of("file." + ext)) + ";charset=UTF-8");
        }
        for (String ext : List.of("log", "html", "htm", "svg", "xml", "yaml", "yml",
                "py", "java", "js", "ts", "sh", "sql")) {
            viewable.put(ext, "text/plain;charset=UTF-8");
        }
        return Map.copyOf(viewable);
    }

    private final SessionOwnership ownership;
    private final CurrentCaller currentCaller;
    private final UserHome userHome;
    private final ManagementRuntime runtime;

    public SessionFileUiService(SessionOwnership ownership, CurrentCaller currentCaller, UserHome userHome,
                                ManagementRuntime runtime) {
        this.ownership = ownership;
        this.currentCaller = currentCaller;
        this.userHome = userHome;
        this.runtime = runtime;
    }

    @UiGet
    public UiResponse browse(String sessionId, @UiQuery boolean dialog) {
        SessionId id = SessionId.of(sessionId);
        var page = new SessionFileListPage(id, browserOfOwned(id)).render();
        return dialog ? UiResponse.patch(SessionUiService.sessionDialog("Files", page)) : UiResponse.page(page);
    }

    @UiGet("/folder")
    public UiPatch folder(String sessionId, @UiQuery(required = true) String root, @UiQuery(fallback = "") String path) {
        SessionId id = SessionId.of(sessionId);
        Optional<SessionFileBrowser> directories = owned(id);
        if (directories.isEmpty() || directories.get().list(root, path).isEmpty()) {
            throw DomainException.notFound("Folder", path);
        }
        return new SessionFileListPage(id, directories.get()).expanded(root, path);
    }

    @UiGet("/content")
    public UiResponse content(String sessionId, @UiQuery(required = true) String root,
                              @UiQuery(required = true) String path, @UiQuery boolean download) throws IOException {
        Optional<SessionFileBrowser> directories = owned(SessionId.of(sessionId));
        SessionFileBrowser.Content file = (directories.isEmpty() ? Optional.<SessionFileBrowser.Content>empty()
                : directories.get().open(root, path)).orElseThrow(() -> DomainException.notFound("File", path));
        String viewAs = download ? null : VIEW_TYPE_BY_EXTENSION.get(extension(file.name()));
        var answer = UiResponse.file(file.name(), viewAs == null ? OCTET_STREAM : viewAs, file.size(), file::stream);
        return viewAs == null ? answer : answer.inline();
    }

    @UiGet("/view")
    public UiPatch view(String sessionId, @UiQuery(required = true) String root,
                        @UiQuery(required = true) String path) throws IOException {
        SessionId id = SessionId.of(sessionId);
        Optional<SessionFileBrowser> directories = owned(id);
        Optional<SessionFileBrowser.Preview> preview = directories.isEmpty() ? Optional.empty()
                : directories.get().preview(root, path);
        if (preview.isEmpty()) {
            return SessionFileListPage.closed().toast(UiToast.error("The file is gone."));
        }
        return new SessionFileListPage(id, directories.get()).opened(root, preview.get());
    }

    @UiPost("/save")
    public UiPatch save(String sessionId, @UiQuery(required = true) String root,
                        @UiQuery(required = true) String path, Map<String, Object> raw) throws IOException {
        SessionId id = SessionId.of(sessionId);
        SessionFileBrowser browser = browserOfOwned(id);
        Object content = raw.get("content");
        Optional<SessionFileBrowser.Entry> saved;
        try {
            saved = browser.write(root, path, content == null ? "" : String.valueOf(content));
        } catch (IllegalArgumentException e) {
            return UiPatch.of().toast(UiToast.error("Not saved: the text is larger than "
                    + SessionFileListPage.humanSize(SessionFileBrowser.MAX_EDIT_BYTES) + "."));
        }
        if (saved.isEmpty()) {
            return UiPatch.of().toast(UiToast.error("Not saved: the file is gone."));
        }
        return new SessionFileListPage(id, browser).saved(root, saved.get());
    }

    @UiPost("/delete")
    public UiPatch delete(String sessionId, @UiQuery(required = true) String root,
                          @UiQuery(required = true) String path) throws IOException {
        SessionFileBrowser browser = browserOfOwned(SessionId.of(sessionId));
        if (!browser.delete(root, path)) {
            return UiPatch.of().toast(UiToast.error("Nothing to delete there."));
        }
        return SessionFileListPage.deleted(root, path);
    }

    @UiGet("/zip")
    public UiResponse zip(@UiPath("sessionId") String sessionIdValue, @UiQuery(required = true) String root,
                          @UiQuery(fallback = "") String path) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        Optional<SessionFileBrowser> directories = owned(sessionId);
        String name = path.isBlank() ? DirectoryLabel.label(root, sessionId) : null;
        Optional<SessionFileBrowser.Archive> archive = directories.isEmpty() ? Optional.empty()
                : directories.get().archive(root, path, name);
        if (archive.isEmpty()) return UiResponse.notFound();
        if (archive.get().tooLarge()) return UiResponse.tooLarge(ZIP_TOO_LARGE);
        return UiResponse.file(archive.get().name(), "application/zip", archive.get()::writeTo);
    }

    private SessionFileBrowser browserOfOwned(SessionId sessionId) {
        return owned(sessionId).orElseThrow(() -> DomainException.notFound("Session", sessionId.value()));
    }

    private Optional<SessionFileBrowser> owned(SessionId sessionId) {
        UserId asking = currentCaller.current().orElse(null);
        if (asking == null) return Optional.empty();
        return ownership.findForWriting(sessionId, asking)
                .map(session -> {
                    WorkspaceProvider provider = environmentServerWorkspaces().orElse(null);
                    if (provider == null) return SessionFileBrowser.of(session, userHome);
                    var files = provider.files(scope(session), ToolBinding.of("file_read"));
                    return new SessionFileBrowser(List.of(), Map.of(files.roots().base().toString(), files));
                });
    }

    private static ToolCallScope scope(ManagedSession session) {
        SessionId id = session.id();
        return new ToolCallScope(Optional.ofNullable(session.userId()), Optional.of(id), session.agentId(),
                Optional.of(session.parentId().orElse(id)),
                session.directories());
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private Optional<WorkspaceProvider> environmentServerWorkspaces() {
        return runtime.find(WorkspaceProvider.class);
    }
}
