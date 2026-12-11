package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.ui.model.UiList;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;

/**
 * The card of what a tool call asks a person: whether the tool may run, with the buttons that
 * decide it, or any other question, with a field for the reply in words.
 *
 * <p>One card for every open question — a root tool call or a sub-agent's —
 * because the answer is a plain dispatch identified by the call id alone and
 * the turn's open interruptions know the rest. The card itself is the question's:
 * its ids differ between two questions of one call.
 *
 * <p>Static by nature: a card is built from a question, not from a session's
 * state, and both the historic render and the live stream need the same one.
 */
public final class InterruptionCardComponent {

    private InterruptionCardComponent() {
    }

    /**
     * @param json              what the card folds away, pretty-printed: for an approval the
     *                          arguments the tool runs with, its binding's fixed ones in, for any
     *                          other question its details
     * @param time              when the question was asked
     * @param askingSessionName the sub-agent session whose call waits, as the chat's agent knows it
     *                          ({@code operator-1}); {@code null} when the chat's own agent asks
     */
    public static UiList.Item card(SessionId sessionId, Interruption question, String json, String time,
                                   String askingSessionName) {
        String asker = askingSessionName == null ? "The agent"
                : "The sub-agent session **`" + askingSessionName + "`**";
        return question.toolApproval().isPresent()
                ? approval(sessionId, question, json, time, asker)
                : reply(sessionId, question, json, time, asker);
    }

    /**
     * One decision on an approval. The three buttons differ in exactly two
     * values — whether it is a yes, and whether it is remembered. Passing them as
     * arguments also hands the encoding of the id to the URI builder.
     */
    private static UiTrigger decision(SessionId sessionId, String interruptionId, boolean approved, boolean remember) {
        return trigger(on(ChatUiController.class)
                .interruptionAnswered(sessionId.value(), interruptionId, approved, remember, null, null));
    }

    private static UiList.Item approval(SessionId sessionId, Interruption question, String argsJson, String time,
                                        String asker) {
        String id = InterruptionListComponent.key(question);
        // Buttons live IN the card body (a plain stack renders them as real,
        // always-visible buttons — item.action() would make them hover icons);
        // the arguments fold away behind their own collapsible row.
        var intro = UiMarkdown.of("interruption-intro-" + id,
                asker + " wants to run **`" + question.call().toolName() + "`**.");
        // "Reject" answers this one call; a rule that denies a tool is something else.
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

    /** The question in words where the call asks one, else what it asks as data, and the field the reply is written in. */
    private static UiList.Item reply(SessionId sessionId, Interruption question, String detailsJson, String time,
                                     String asker) {
        String id = InterruptionListComponent.key(question);
        String formId = "interruption-reply-" + id;
        var form = UiForm.of(formId, null)
                .field(UiField.textarea("text", "Your answer", "").asEditable().asRequired())
                .action(UiAction.primary("interruption-answer-" + id, "Answer").icon("send")
                        .onClick(trigger(on(ChatUiController.class)
                                .interruptionAnswered(sessionId.value(), question.id(), null, null, null, null), formId)));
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
