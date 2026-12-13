package ai.mindconnect.agent.chat.ui.directory;

import ai.mindconnect.agent.api.service.SessionDirectoryChange;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.component.DirectoryPickerComponent;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** Chat UI: the dialog that browses the server's folders and sets the chat's working and additional directories. */
public final class ChatDirectoryDialog {

    private final WorkingDirBrowser dirBrowser;
    private final SessionDirectoryChange sessionDirectoryChange;
    private final SessionDirectoryPolicy directoryPolicy;
    private final ChatComposer composer;

    public ChatDirectoryDialog(WorkingDirBrowser dirBrowser, SessionDirectoryChange sessionDirectoryChange,
                               SessionDirectoryPolicy directoryPolicy, ChatComposer composer) {
        this.dirBrowser = dirBrowser;
        this.sessionDirectoryChange = sessionDirectoryChange;
        this.directoryPolicy = directoryPolicy;
        this.composer = composer;
    }

    public static String pathOf(Map<String, Object> raw) {
        String path = raw == null ? null : new FormBody(raw).str(DirectoryPickerComponent.PATH_FIELD);
        return path == null || path.isBlank() ? null : path.trim();
    }

    public UiPatch dialog(ManagedSession session) {
        return DialogPatch.open(ChatShellComponent.DIALOG_ID, "Working directory",
                pickerForm(session, session.directories().workingDirectory().map(String::valueOf).orElse(null)));
    }

    public UiPatch browse(ManagedSession session, String path) {
        return redrawnPicker(session, dirBrowser.list(session.userId().value(), path));
    }

    public UiPatch use(ManagedSession session, Map<String, Object> raw) {
        var saved = sessionDirectoryChange.changeDirectories(session.id(),
                session.directories().withWorkingDirectory(Optional.ofNullable(pathOf(raw)).map(Path::of)));
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(ChatShellComponent.DIALOG_ID))
                .patch(composer.refresh(saved))
                .toast(UiToast.success(saved.directories().workingDirectory().isPresent()
                        ? "Working directory: " + saved.directories().workingDirectory().get()
                        : "Working in the server's default directory.").title("Working directory"));
    }

    public UiPatch create(ManagedSession session, Map<String, Object> raw) {
        String name = raw == null ? null : new FormBody(raw).str(DirectoryPickerComponent.NEW_FOLDER_FIELD);
        var created = dirBrowser.create(session.userId().value(), pathOf(raw), name);
        return redrawnPicker(session, dirBrowser.list(session.userId().value(), created.toString()))
                .toast(UiToast.success("Created " + created).title("New folder"));
    }

    public UiPatch add(ManagedSession session, Map<String, Object> raw) {
        String path = pathOf(raw);
        if (path == null) throw new IllegalArgumentException("Type or pick a directory to add first");
        var saved = sessionDirectoryChange.changeDirectories(session.id(), session.directories().withAdditionalDirectories(
                Stream.concat(session.directories().additionalDirectories().stream(), Stream.of(Path.of(path)))
                        .toList()));
        return redrawnPicker(saved, dirBrowser.list(saved.userId().value(), path))
                .toast(UiToast.success("Added " + path).title("Additional directories"));
    }

    public UiPatch remove(ManagedSession session, String path) {
        var saved = sessionDirectoryChange.changeDirectories(session.id(), session.directories().withAdditionalDirectories(
                session.directories().additionalDirectories().stream().filter(d -> !d.toString().equals(path)).toList()));
        return redrawnPicker(saved, dirBrowser.list(saved.userId().value(),
                        saved.directories().workingDirectory().map(String::valueOf).orElse(null)))
                .toast(UiToast.success("Removed " + path).title("Additional directories"));
    }

    private UiForm pickerForm(ManagedSession session, String path) {
        WorkingDirBrowser.Listing listing;
        try {
            listing = dirBrowser.list(session.userId().value(), path);
        } catch (RuntimeException e) {
            listing = dirBrowser.list(session.userId().value(), null);
        }
        return DirectoryPickerComponent.form(session.id(), session, directoryPolicy.ownDirectory(session), listing);
    }

    private UiPatch redrawnPicker(ManagedSession session, WorkingDirBrowser.Listing listing) {
        return UiPatch.of().patch(UiPatch.Operation.replace(DirectoryPickerComponent.ID,
                DirectoryPickerComponent.form(session.id(), session, directoryPolicy.ownDirectory(session), listing)));
    }
}
