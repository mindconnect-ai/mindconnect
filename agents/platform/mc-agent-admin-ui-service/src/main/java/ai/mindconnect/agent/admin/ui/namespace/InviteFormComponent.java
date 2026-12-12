package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;

import java.util.List;

/** The form that invites somebody into a namespace by e-mail address and role. */
public final class InviteFormComponent {

    private InviteFormComponent() {
    }

    /** {@code error} keeps the form open with the reason; {@code target} is where it posts. */
    public static UiForm of(String formId, String title, String error, String target) {
        UiForm form = UiForm.of(formId, title)
                .field(UiField.text("email", "Invite", null).asEditable().asRequired()
                        .placeholder("e-mail address, as their account carries it")
                        .hint("The address they sign in with. They do not have to have signed in yet — "
                                + "the membership is waiting when they do."))
                .field(UiField.select("role", "May", NamespaceRole.USER.name(), List.of(
                                UiField.Option.of(NamespaceRole.USER.name(), "Use it — chat, and run its workflows"),
                                UiField.Option.of(NamespaceRole.ADMIN.name(), "Shape it — everything, except deleting it")))
                        .asEditable()
                        .hint("A user sees the chat and the workflows and nothing else; an admin also creates and "
                                + "changes agents, LLM configs, workflows and the namespace's variables."))
                .action(UiAction.primary(formId + "-send", "Invite").icon("user-plus")
                        .dispatch("POST", target, formId));
        if (error != null) {
            form.error(error);
        }
        return form;
    }
}
