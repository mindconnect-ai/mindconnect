package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiPath;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.page.SessionFilesPage;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.agent.chat.ui.component.DirectoryPickerComponent;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The session's Files dialog: browse the session's directories and view,
 * download, edit or delete what is in them — what the agent wrote with {@code bash} or
 * {@code code_execute}, which reaches the user no other way.
 *
 * <p>Only the session's owner gets anything, not even an admin of its namespace
 * as in the other session dialogs; any other session is not found. These are
 * real files from real directories, a project checkout among them.
 */
@UiEndpoint(name = "SessionFile", value = SessionFileUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class SessionFileUiService {

    public static final String API = "/admin/api/sessions/{sessionId}/files";

    /** What a folder too large to zip is refused with. */
    public static final String ZIP_TOO_LARGE = "The folder is too large to download as a zip "
            + "(at most " + SessionFileBrowser.MAX_ARCHIVE_FILES + " files and "
            + SessionFilesPage.humanSize(SessionFileBrowser.MAX_ARCHIVE_BYTES) + ").";

    private static final String OCTET_STREAM = "application/octet-stream";

    /**
     * What a file is shown as when viewed. Anything that could run script in
     * the admin's origin — HTML, SVG, XML — is shown as its source; a type not
     * listed here is only downloaded.
     */
    private static final Map<String, String> VIEWABLE = viewable();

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
    /** Who is asking; empty when nobody is signed in, who finds no session. */
    private final Supplier<Optional<UserId>> caller;
    private final UserHome userHome;
    /** Where the tools keep a session's files when not on this machine — a virtual environment server. */
    private final Supplier<Optional<WorkspaceProvider>> workspaces;

    public SessionFileUiService(SessionOwnership ownership, Supplier<Optional<UserId>> caller, UserHome userHome,
                                Supplier<Optional<WorkspaceProvider>> workspaces) {
        this.ownership = ownership;
        this.caller = caller;
        this.userHome = userHome;
        this.workspaces = workspaces;
    }

    /** The dialog, or the page when not {@code dialog}. Page or patch. */
    @UiGet
    public UiResponse browse(String sessionId, @UiQuery boolean dialog) {
        SessionId id = SessionId.of(sessionId);
        var page = new SessionFilesPage(id, browserOfOwned(id)).render();
        return dialog ? UiResponse.patch(SessionUiService.sessionDialog("Files", page)) : UiResponse.page(page);
    }

    /** One folder filled and open, replacing its node — for a folder the dialog did not fill up front; no path is the top. */
    @UiGet("/folder")
    public UiPatch folder(String sessionId, @UiQuery(required = true) String root, @UiQuery(fallback = "") String path) {
        SessionId id = SessionId.of(sessionId);
        Optional<SessionFileBrowser> directories = owned(id);
        if (directories.isEmpty() || directories.get().list(root, path).isEmpty()) {
            throw DomainException.notFound("Folder", path);
        }
        return new SessionFilesPage(id, directories.get()).expanded(root, path);
    }

    /** One file's bytes, with its length — as an attachment with {@code download}, else in a form safe to view. */
    @UiGet("/content")
    public UiResponse content(String sessionId, @UiQuery(required = true) String root,
                              @UiQuery(required = true) String path, @UiQuery boolean download) throws IOException {
        Optional<SessionFileBrowser> directories = owned(SessionId.of(sessionId));
        SessionFileBrowser.Content file = (directories.isEmpty() ? Optional.<SessionFileBrowser.Content>empty()
                : directories.get().open(root, path)).orElseThrow(() -> DomainException.notFound("File", path));
        String viewAs = download ? null : VIEWABLE.get(extension(file.name()));
        var answer = UiResponse.file(file.name(), viewAs == null ? OCTET_STREAM : viewAs, file.size(), file::stream);
        return viewAs == null ? answer : answer.inline();
    }

    /** A file in the viewer, in the tree's place: its text to edit, a frame, or a note to download it. */
    @UiGet("/view")
    public UiPatch view(String sessionId, @UiQuery(required = true) String root,
                        @UiQuery(required = true) String path) throws IOException {
        SessionId id = SessionId.of(sessionId);
        Optional<SessionFileBrowser> directories = owned(id);
        Optional<SessionFileBrowser.Preview> preview = directories.isEmpty() ? Optional.empty()
                : directories.get().preview(root, path);
        if (preview.isEmpty()) {
            return SessionFilesPage.closed().toast(UiToast.error("The file is gone."));
        }
        return new SessionFilesPage(id, directories.get()).opened(root, preview.get());
    }

    /** The editor's text, {@code content} of the form, written back to its file; the file must still be there. */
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
                    + SessionFilesPage.humanSize(SessionFileBrowser.MAX_EDIT_BYTES) + "."));
        }
        if (saved.isEmpty()) {
            return UiPatch.of().toast(UiToast.error("Not saved: the file is gone."));
        }
        return new SessionFilesPage(id, browser).saved(root, saved.get());
    }

    /** A file, or a folder with everything in it, deleted; a directory of the session itself never is. */
    @UiPost("/delete")
    public UiPatch delete(String sessionId, @UiQuery(required = true) String root,
                          @UiQuery(required = true) String path) throws IOException {
        SessionFileBrowser browser = browserOfOwned(SessionId.of(sessionId));
        if (!browser.delete(root, path)) {
            return UiPatch.of().toast(UiToast.error("Nothing to delete there."));
        }
        return SessionFilesPage.deleted(root, path);
    }

    /**
     * A folder and everything below it as a zip, written straight to the answer; not found for none the caller may
     * have. One past the archive limits is refused with {@link #ZIP_TOO_LARGE} before anything is written.
     */
    @UiGet("/zip")
    public UiResponse zip(@UiPath("sessionId") String sessionIdValue, @UiQuery(required = true) String root,
                          @UiQuery(fallback = "") String path) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        Optional<SessionFileBrowser> directories = owned(sessionId);
        // A directory is named the way the dialog shows it: the chat's own is not its session id.
        String name = path.isBlank() ? DirectoryPickerComponent.label(root, sessionId) : null;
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
        UserId asking = caller.get().orElse(null);
        if (asking == null) return Optional.empty();
        return ownership.owned(sessionId, asking)
                .map(session -> {
                    WorkspaceProvider provider = workspaces.get().orElse(null);
                    if (provider == null) return SessionFileBrowser.of(session, userHome);
                    // With an environment server the session's files are its workspace there: bash and
                    // code_execute write into it, and the uploads are copied into it. It is the only
                    // directory shown, under the path the tools and the container use.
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
}
