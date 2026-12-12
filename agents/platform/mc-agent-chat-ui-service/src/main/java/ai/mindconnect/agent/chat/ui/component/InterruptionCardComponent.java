package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.TurnRoutes;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTrigger;

import ai.mindconnect.ui.model.UiList;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;

/**
 * The card of what a tool call asks a person: whether the tool may run, with the buttons that
 * decide it, or any other question, with a field for the reply in words.
 */
public final class InterruptionCardComponent {

    private InterruptionCardComponent() {
    }

    public static UiList.Item card(SessionId sessionId, Interruption question, String json, String time,
                                   String askingSessionName) {
        String asker = askingSessionName == null ? "The agent"
                : "The sub-agent session **`" + askingSessionName + "`**";
        return question.toolApproval().isPresent()
                ? approval(sessionId, question, json, time, asker)
                : reply(sessionId, question, json, time, asker);
    }

    private static UiTrigger decision(SessionId sessionId, String interruptionId, boolean approved, boolean remember) {
        return TurnRoutes.INTERRUPTION_ANSWERED.to(sessionId.value()).query("interruptionId", interruptionId)
                .query("approved", approved).query("remember", remember).trigger();
    }

    private static UiList.Item approval(SessionId sessionId, Interruption question, String argsJson, String time,
                                        String asker) {
        String id = InterruptionListComponent.key(question);
        var intro = UiMarkdown.of("interruption-intro-" + id,
                asker + " wants to run **`" + question.call().toolName() + "`**.");
        List<UiAction> choices = new ArrayList<>(List.of(
                UiAction.danger("interruption-deny-" + id, "Reject")
                        .onClick(decision(sessionId, question.id(), false, false)),
                UiAction.secondary("interruption-once-" + id, "Allow once")
                        .onClick(decision(sessionId, question.id(), true, false))));
        if (question.approvableForSession()) {
            choices.add(UiAction.primary("interruption-session-" + id, "Allow for this session")
                    .onClick(decision(sessionId, question.id(), true, true)));
        }
        var buttons = UiStack.of(choices.toArray(UiNode[]::new))
                .direction(UiStack.Direction.HORIZONTAL)
                .gap(8);
        return UiList.Item.of(InterruptionListComponent.cardId(question), "Approval required  [" + time + "]")
                .content(body(id, intro, folded(id, "Parameters", argsJson), buttons));
    }

    private static UiList.Item reply(SessionId sessionId, Interruption question, String detailsJson, String time,
                                     String asker) {
        String id = InterruptionListComponent.key(question);
        String formId = "interruption-reply-" + id;
        var form = UiForm.of(formId, null)
                .field(UiField.textarea("text", "Your answer", "").asEditable().asRequired())
                .action(UiAction.primary("interruption-answer-" + id, "Answer").icon("send")
                        .onClick(TurnRoutes.interruptionAnswered(formId, sessionId.value(), question.id(), null, null)));
        if (question.question().isPresent()) {
            var asked = UiMarkdown.of("interruption-intro-" + id,
                    asker + " asks:\n\n" + MarkdownText.safe(question.question().get()));
            return UiList.Item.of(InterruptionListComponent.cardId(question), "Question  [" + time + "]").content(body(id, asked, form));
        }
        var intro = UiMarkdown.of("interruption-intro-" + id,
                asker + " waits for an answer to **`" + question.call().toolName() + "`** (`" + question.kind() + "`).");
        return UiList.Item.of(InterruptionListComponent.cardId(question), "Answer required  [" + time + "]")
                .content(body(id, intro, folded(id, "Details", detailsJson), form));
    }

    private static UiList folded(String id, String label, String json) {
        var folded = UiList.of("interruption-params-list-" + id, null);
        folded.item(UiList.Item.of("interruption-params-" + id, label)
                .collapsible("show", false)
                .content(UiMarkdown.of("interruption-args-" + id, MarkdownText.fenced("json", json))));
        return folded;
    }

    private static UiStack body(String id, UiNode... parts) {
        var body = UiStack.of(parts);
        body.setId("interruption-body-" + id);
        body.withCssClass("interruption-request");
        return body;
    }
}
