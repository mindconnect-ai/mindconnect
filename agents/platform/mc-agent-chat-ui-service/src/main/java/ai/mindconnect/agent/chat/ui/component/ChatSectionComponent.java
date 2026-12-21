package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;

import java.util.ArrayList;
import java.util.List;

/** Chat UI: the form that files a chat under a section of the history — one that exists, a new one, or none. */
public final class ChatSectionComponent {

    public static final String TITLE = "Move to section";

    /** The field that picks a section that exists; empty for none. */
    public static final String SECTION = "section";

    /** The field that names a new section; it wins over the pick when filled in. */
    public static final String NEW_SECTION = "newSection";

    private ChatSectionComponent() {
    }

    public static UiForm form(ManagedSession chat, List<String> sections) {
        String id = "chat-section-form-" + chat.id().value();
        List<UiField.Option> options = new ArrayList<>();
        options.add(UiField.Option.of("", "No section"));
        sections.forEach(name -> options.add(UiField.Option.of(name, name)));
        return UiForm.of(id, TITLE)
                .field(UiField.select(SECTION, "Section", ChatSection.of(chat).orElse(""), options).asEditable())
                .field(UiField.text(NEW_SECTION, "Or a new section", null).asEditable())
                .action(UiAction.primary("save", "Move").icon("folder")
                        .onClick(ChatSessionRoutes.moveToSection(id, chat.id().value())))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ChatShellComponent.DIALOG_ID)));
    }
}
