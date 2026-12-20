package ai.mindconnect.agent.chat.ui.directory;

import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.component.DirectoryPickerComponent;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.WorkingDirectoryBrowser;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Chat UI: the dialog that browses the server's folders and sets the chat's working and additional directories. The
 * folders are those of the chat's owner, in the namespace the chat is open in.
 */
public final class ChatDirectoryDialog {

    private final LocalManagementRuntime runtime;
    private final ChatComposer composer;

    public ChatDirectoryDialog(LocalManagementRuntime runtime, ChatComposer composer) {
        this.runtime = runtime;
        this.composer = composer;
    }

    public static String pathOf(Map<String, Object> raw) {
        String path = raw == null ? null : new FormBody(raw).str(DirectoryPickerComponent.PATH_FIELD);
        return path == null || path.isBlank() ? null : path.trim();
    }

    public UiPatch dialog(ManagedSessionHandle chat) {
        ManagedSession session = chat.getManagedSession();
        return DialogPatch.open(ChatShellComponent.DIALOG_ID, "Working directory",
                pickerForm(chat, session, session.directories().workingDirectory().map(String::valueOf).orElse(null)));
    }

    public UiPatch browse(ManagedSessionHandle chat, String path) {
        ManagedSession session = chat.getManagedSession();
        return redrawnPicker(chat, session, ownersFolders(chat, session).list(path));
    }

    public UiPatch use(ManagedSessionHandle session, Map<String, Object> raw) {
        return workIn(session, pathOf(raw)).patch(UiPatch.Operation.remove(ChatShellComponent.DIALOG_ID));
    }

    /** Makes {@code path} the chat's working directory; null takes the chat back to the server's default. */
    public UiPatch workIn(ManagedSessionHandle session, String path) {
        var saved = session.changeDirectories(session.getSession().directories()
                .withWorkingDirectory(Optional.ofNullable(path).map(Path::of)));
        return UiPatch.of()
                .patch(composer.refresh(saved))
                .toast(UiToast.success(saved.directories().workingDirectory().isPresent()
                        ? "Working directory: " + saved.directories().workingDirectory().get()
                        : "Working in the server's default directory.").title("Working directory"));
    }

    public UiPatch create(ManagedSessionHandle chat, Map<String, Object> raw) {
        ManagedSession session = chat.getManagedSession();
        String name = raw == null ? null : new FormBody(raw).str(DirectoryPickerComponent.NEW_FOLDER_FIELD);
        WorkingDirectoryBrowser ownersBrowser = ownersFolders(chat, session);
        var created = ownersBrowser.create(pathOf(raw), name);
        return redrawnPicker(chat, session, ownersBrowser.list(created.toString()))
                .toast(UiToast.success("Created " + created).title("New folder"));
    }

    public UiPatch add(ManagedSessionHandle session, Map<String, Object> raw) {
        String path = pathOf(raw);
        if (path == null) throw new IllegalArgumentException("Type or pick a directory to add first");
        SessionDirectories directories = session.getSession().directories();
        var saved = session.changeDirectories(directories.withAdditionalDirectories(
                Stream.concat(directories.additionalDirectories().stream(), Stream.of(Path.of(path))).toList()));
        return redrawnPicker(session, saved, ownersFolders(session, saved).list(path))
                .toast(UiToast.success("Added " + path).title("Additional directories"));
    }

    public UiPatch remove(ManagedSessionHandle session, String path) {
        SessionDirectories directories = session.getSession().directories();
        var saved = session.changeDirectories(directories.withAdditionalDirectories(
                directories.additionalDirectories().stream().filter(d -> !d.toString().equals(path)).toList()));
        return redrawnPicker(session, saved, ownersFolders(session, saved).list(
                        saved.directories().workingDirectory().map(String::valueOf).orElse(null)))
                .toast(UiToast.success("Removed " + path).title("Additional directories"));
    }

    private UiForm pickerForm(ManagedSessionHandle chat, ManagedSession session, String path) {
        WorkingDirectoryBrowser ownersBrowser = ownersFolders(chat, session);
        WorkingDirectoryListing listing;
        try {
            listing = ownersBrowser.list(path);
        } catch (RuntimeException e) {
            listing = ownersBrowser.list(null);
        }
        return DirectoryPickerComponent.form(session.id(), session, chat.findOwnDirectory(), listing);
    }

    private UiPatch redrawnPicker(ManagedSessionHandle chat, ManagedSession session, WorkingDirectoryListing listing) {
        return UiPatch.of().patch(UiPatch.Operation.replace(DirectoryPickerComponent.ID,
                DirectoryPickerComponent.form(session.id(), session, chat.findOwnDirectory(), listing)));
    }

    /** The folders the chat's owner may pick from, in the namespace of the request. */
    private WorkingDirectoryBrowser ownersFolders(ManagedSessionHandle chat, ManagedSession session) {
        return runtime.in(runtime.scope().withUser(session.userId())).workingDirectoryBrowser();
    }
}
