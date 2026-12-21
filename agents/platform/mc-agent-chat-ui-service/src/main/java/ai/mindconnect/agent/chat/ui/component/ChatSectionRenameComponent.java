package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;

/** Chat UI: the form that gives a section of the history another name, for every chat that stands in it. */
public final class ChatSectionRenameComponent {

    public static final String TITLE = "Rename section";

    public static final String NAME = "name";

    private ChatSectionRenameComponent() {
    }

    public static UiForm form(String section) {
        String sectionId = ChatSection.id(section);
        String id = "chat-section-rename-" + sectionId;
        return UiForm.of(id, TITLE)
                .field(UiField.text(NAME, "Name", section).asEditable().asRequired())
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(ChatSessionRoutes.renameSection(id, sectionId)))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ChatShellComponent.DIALOG_ID)));
    }
}
