package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.nio.file.Path;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * The chat's directory dialog, a folder chooser. The path field is the one
 * state: a folder clicked below lands in it, and <i>Use this folder</i> takes
 * whatever it says, empty for the server's default directory.
 *
 * <p>The tree is the {@link WorkingDirBrowser}'s: what the working-dir
 * policy allows and nothing beyond.
 */
public final class DirectoryPickerComponent {

    /** Browsing redraws the form under it. */
    public static final String ID = "chat-dir-picker";

    /**
     * Not {@code path}: the client sends a form's fields along with every
     * action in it, and Spring would join the field with Up's own {@code path}
     * query parameter by a comma.
     */
    public static final String PATH_FIELD = "dir";

    public static final String NEW_FOLDER_FIELD = "newFolder";

    private DirectoryPickerComponent() {}

    public static UiForm form(SessionId sessionId, ManagedSession session, WorkingDirBrowser.Listing listing) {
        var form = UiForm.of(ID, null)
                .field(UiField.text(PATH_FIELD, "Working directory", listing.current())
                        .asEditable()
                        .placeholder("The server's default directory")
                        .hint("Type a path, or step into a folder below. Relative paths, bash "
                                + "and the model's sense of where it is all mean this directory; "
                                + "empty means the server's default.")
                        .trailing(UiAction.secondary("go", "Open").icon("folder-open")
                                .onClick(trigger(on(ChatUiController.class).goDir(sessionId, null, null), ID))))
                .content(UiStack.of(ID + "-lists").gap(12)
                        .child(folders(sessionId, listing))
                        .child(additional(sessionId, session, listing)))
                .action(UiAction.primary("use", "Use this folder").icon("check")
                        .onClick(trigger(on(ChatUiController.class).useDir(sessionId, null, null), ID)))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(trigger(on(ChatUiController.class).closeDialog())));
        return form;
    }

    private static UiNode folders(SessionId sessionId, WorkingDirBrowser.Listing listing) {
        var list = UiList.of(ID + "-folders", "Folders in " + label(listing.current(), sessionId)).icon("folder");
        if (listing.parent() != null) {
            list.action(UiAction.secondary("up", "Up").icon("corner-left-up")
                    .onClick(trigger(on(ChatUiController.class).browseDirs(sessionId, listing.parent(), null))));
        }
        for (String dir : listing.subdirs()) {
            list.item(UiList.Item.of(ID + "-f-" + itemId(dir), label(dir, sessionId)).icon("folder")
                    .onClick(trigger(on(ChatUiController.class).browseDirs(sessionId, dir, null))));
        }
        if (listing.subdirs().isEmpty()) {
            list.item(UiList.Item.of(ID + "-f-none", "No folders inside"));
        }
        var stack = UiStack.of(ID + "-tree").gap(4).child(list);
        stack.child(UiField.text(NEW_FOLDER_FIELD, "New folder", null)
                .asEditable()
                .placeholder("Name of a folder to create in " + label(listing.current(), sessionId))
                .trailing(UiAction.secondary("create", "Create").icon("folder-plus")
                        .onClick(trigger(on(ChatUiController.class).createDir(sessionId, null, null), ID))));
        if (listing.truncated()) {
            stack.child(UiText.of(ID + "-more", "Only the first " + WorkingDirBrowser.MAX_ENTRIES
                    + " folders are shown — type the path instead."));
        }
        if (listing.root() != null) {
            stack.child(UiText.of(ID + "-root", "Anything under " + listing.root() + " goes."));
        }
        return stack;
    }

    /** The add button names the folder, so "this folder" is never in doubt. */
    private static UiNode additional(SessionId sessionId, ManagedSession session, WorkingDirBrowser.Listing listing) {
        var list = UiList.of(ID + "-extra", "Additional directories").icon("folder-plus")
                .action(UiAction.secondary("add", "Add " + label(listing.current(), sessionId)).icon("add")
                        .onClick(trigger(on(ChatUiController.class).addDir(sessionId, null, null), ID)));
        for (String dir : session.directories().additionalDirectories().stream().map(String::valueOf).toList()) {
            list.item(UiList.Item.of(ID + "-x-" + itemId(dir), dir).icon("folder")
                    .action(UiAction.danger("remove", "Remove").icon("remove")
                            .onClick(trigger(on(ChatUiController.class).removeDir(sessionId, dir, null)))));
        }
        if (session.directories().additionalDirectories().isEmpty()) {
            list.item(UiList.Item.of(ID + "-x-none", "None yet. Step into a folder above — a library next to "
                    + "the project, a data folder — and add it here; the chat then reaches it by absolute "
                    + "path beside its working directory. Add as many as you need, then go back to the "
                    + "project and use it."));
        }
        return list;
    }

    /** A path as a DOM id: URL-encoded, so it is unique and free of slashes and spaces. */
    private static String itemId(String dir) {
        return java.net.URLEncoder.encode(dir, java.nio.charset.StandardCharsets.UTF_8);
    }

    public static final String SESSION_DIR = "Session dir";

    /** The folder's own name, except the chat's own directory, which would show the session id. */
    public static String label(String dir, SessionId sessionId) {
        String name = name(dir);
        return sessionId != null && name.equals(sessionId.value()) ? SESSION_DIR : name;
    }

    /** The last segment of a path — the folder's own name; the path itself at a root. */
    static String name(String dir) {
        Path file = Path.of(dir).getFileName();
        return file == null ? dir : file.toString();
    }
}
