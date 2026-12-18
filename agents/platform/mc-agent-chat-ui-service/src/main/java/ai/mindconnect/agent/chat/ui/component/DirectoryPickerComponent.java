package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.ChatDirectoryRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.DirectoryLabel;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.Optional;

/** Chat UI: the working-directory dialog, a folder chooser over what the working-dir policy allows. */
public final class DirectoryPickerComponent {

    public static final String ID = "chat-dir-picker";

    public static final String PATH_FIELD = "dir";

    public static final String NEW_FOLDER_FIELD = "newFolder";

    private DirectoryPickerComponent() {}

    public static UiForm form(SessionId sessionId, ManagedSession session, Optional<String> ownDirectory,
                              WorkingDirectoryListing listing) {
        var form = UiForm.of(ID, null)
                .field(UiField.text(PATH_FIELD, "Working directory", listing.current())
                        .asEditable()
                        .placeholder("The server's default directory")
                        .hint("Type a path, or step into a folder below. Relative paths, bash "
                                + "and the model's sense of where it is all mean this directory; "
                                + "empty means the server's default.")
                        .trailing(UiAction.secondary("go", "Open").icon("folder-open")
                                .onClick(ChatDirectoryRoutes.goToDirectory(ID, sessionId.value()))))
                .content(UiStack.of(ID + "-lists").gap(12)
                        .child(folders(sessionId, listing))
                        .child(additional(sessionId, session, ownDirectory, listing)))
                .action(UiAction.primary("use", "Use this folder").icon("check")
                        .onClick(ChatDirectoryRoutes.useDirectory(ID, sessionId.value())))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ChatShellComponent.DIALOG_ID)));
        return form;
    }

    private static UiNode folders(SessionId sessionId, WorkingDirectoryListing listing) {
        var list = UiList.of(ID + "-folders", "Folders in " + DirectoryLabel.label(listing.current(), sessionId)).icon("folder");
        if (listing.parent() != null) {
            list.action(UiAction.secondary("up", "Up").icon("corner-left-up")
                    .onClick(ChatDirectoryRoutes.browseDirectories(sessionId.value(), listing.parent())));
        }
        for (String dir : listing.subdirs()) {
            list.item(UiList.Item.of(ID + "-f-" + itemId(dir), DirectoryLabel.label(dir, sessionId)).icon("folder")
                    .onClick(ChatDirectoryRoutes.browseDirectories(sessionId.value(), dir)));
        }
        if (listing.subdirs().isEmpty()) {
            list.item(UiList.Item.of(ID + "-f-none", "No folders inside"));
        }
        var stack = UiStack.of(ID + "-tree").gap(4).child(list);
        stack.child(UiField.text(NEW_FOLDER_FIELD, "New folder", null)
                .asEditable()
                .placeholder("Name of a folder to create in " + DirectoryLabel.label(listing.current(), sessionId))
                .trailing(UiAction.secondary("create", "Create").icon("folder-plus")
                        .onClick(ChatDirectoryRoutes.createDirectory(ID, sessionId.value()))));
        if (listing.truncated()) {
            stack.child(UiText.of(ID + "-more", "Only the first " + WorkingDirectoryListing.MAX_ENTRIES
                    + " folders are shown — type the path instead."));
        }
        if (listing.root() != null) {
            stack.child(UiText.of(ID + "-root", "Anything under " + listing.root() + " goes."));
        }
        return stack;
    }

    private static UiNode additional(SessionId sessionId, ManagedSession session, Optional<String> ownDirectory,
                                     WorkingDirectoryListing listing) {
        var list = UiList.of(ID + "-extra", "Additional directories").icon("folder-plus")
                .action(UiAction.secondary("add", "Add " + DirectoryLabel.label(listing.current(), sessionId)).icon("add")
                        .onClick(ChatDirectoryRoutes.addDirectory(ID, sessionId.value())));
        for (String dir : session.directories().additionalDirectories().stream().map(String::valueOf).toList()) {
            if (ownDirectory.filter(dir::equals).isPresent()) {
                list.item(UiList.Item.of(ID + "-x-" + itemId(dir), dir + " — " + DirectoryLabel.SESSION_DIR
                        + ", kept for the chat's uploads").icon("folder"));
                continue;
            }
            list.item(UiList.Item.of(ID + "-x-" + itemId(dir), dir).icon("folder")
                    .action(UiAction.danger("remove", "Remove").icon("remove")
                            .onClick(ChatDirectoryRoutes.removeDirectory(sessionId.value(), dir))));
        }
        if (session.directories().additionalDirectories().isEmpty()) {
            list.item(UiList.Item.of(ID + "-x-none", "None yet. Step into a folder above — a library next to "
                    + "the project, a data folder — and add it here; the chat then reaches it by absolute "
                    + "path beside its working directory. Add as many as you need, then go back to the "
                    + "project and use it."));
        }
        return list;
    }

    private static String itemId(String dir) {
        return java.net.URLEncoder.encode(dir, java.nio.charset.StandardCharsets.UTF_8);
    }
}
