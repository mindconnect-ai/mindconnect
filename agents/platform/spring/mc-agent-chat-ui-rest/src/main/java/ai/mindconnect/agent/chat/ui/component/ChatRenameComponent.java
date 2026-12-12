package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/** Chat UI: the form that renames a chat, saved to the chat or closed without a change. */
public final class ChatRenameComponent {

    public static final String TITLE = "Rename chat";

    private ChatRenameComponent() {
    }

    public static UiForm form(SessionId sessionId, String current) {
        String id = "chat-rename-" + sessionId.value();
        return UiForm.of(id, TITLE)
                .field(UiField.text("title", "Title", current).asEditable().asRequired())
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(trigger(on(ChatUiController.class).rename(sessionId.value(), null, null), id)))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ChatShellComponent.DIALOG_ID)));
    }
}
