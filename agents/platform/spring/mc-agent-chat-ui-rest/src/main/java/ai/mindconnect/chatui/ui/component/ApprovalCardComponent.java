package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.chatui.ui.controller.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.ui.model.UiList;

import ai.mindconnect.agent.SessionId;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The card that asks a human whether a tool may run.
 *
 * <p>One shape for every open question — a root tool call or a sub-agent's —
 * because the answer is a plain dispatch identified by the call id alone and
 * the turn's open interruptions know the rest.
 *
 * <p>Static by nature: a card is built from a request, not from a session's
 * state, and both the historic render and the live stream need the same one.
 */
public final class ApprovalCardComponent {

    private ApprovalCardComponent() {
    }

    /** The tool name and pretty-printed arguments out of a request's content JSON. */
    public record ApprovalCall(String toolName, String argsJson) { }

    /** @param json the mapper that reads the request and pretty-prints its arguments */
    public static ApprovalCall parseApprovalContent(String content, ObjectMapper json) {
        String toolName = "?";
        String argsJson = "{}";
        try {
            var node = json.readTree(content);
            if (node.hasNonNull("name")) toolName = node.get("name").asText();
            if (node.has("arguments")) {
                argsJson = json.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(node.get("arguments"));
            }
        } catch (Exception ignored) {
            // unreadable content — the card still renders with the raw call id
        }
        return new ApprovalCall(toolName, argsJson);
    }

    /**
     * One answer to an approval card. The three buttons differ in exactly two
     * values — whether it is a yes, and how far it reaches. Passing them as
     * arguments also hands the encoding of callId to the URI builder.
     */
    private static UiTrigger answer(SessionId sessionId, String callId, boolean approved, String scope) {
        return trigger(on(ChatUiController.class)
                .approvalAnswered(sessionId.value(), callId, approved, scope, null));
    }

    /**
     * @param askingSessionName the sub-agent session whose call waits, as the chat's agent knows it
     *                          ({@code operator-1}); {@code null} when the chat's own agent asks
     * @param argsJson          the arguments the tool runs with, its binding's fixed ones in
     * @param forSession        whether "allow for this session" would count: offered only then
     */
    public static UiList.Item approvalCard(SessionId sessionId, String callId,
                                           String toolName, String argsJson, String time,
                                           String askingSessionName, boolean forSession) {

        // Buttons live IN the card body (a plain stack renders them as real,
        // always-visible buttons — item.action() would make them hover icons);
        // the arguments fold away behind their own collapsible row.
        String asker = askingSessionName == null ? "The agent"
                : "The sub-agent session **`" + askingSessionName + "`**";
        var intro = UiMarkdown.of("approval-intro-" + callId,
                asker + " wants to run **`" + toolName + "`**.");
        var params = ai.mindconnect.ui.model.UiList.of("approval-params-list-" + callId, null);
        params.item(UiList.Item.of("approval-params-" + callId, "Parameters")
                .collapsible("show", false)
                .content(UiMarkdown.of("approval-args-" + callId,
                        MarkdownText.fenced("json", argsJson))));
        // "Reject" answers this one call; a rule that denies a tool is something else.
        List<UiAction> choices = new ArrayList<>(List.of(
                UiAction.danger("approval-deny-" + callId, "Reject")
                        .onClick(answer(sessionId, callId, false, "once")),
                UiAction.secondary("approval-once-" + callId, "Allow once")
                        .onClick(answer(sessionId, callId, true, "once"))));
        if (forSession) {
            choices.add(UiAction.primary("approval-session-" + callId, "Allow for this session")
                    .onClick(answer(sessionId, callId, true, "session")));
        }
        var buttons = ai.mindconnect.ui.model.UiStack.of(choices.toArray(UiNode[]::new))
                .direction(ai.mindconnect.ui.model.UiStack.Direction.HORIZONTAL)
                .gap(8);
        var bodyStack = ai.mindconnect.ui.model.UiStack.of(intro, params, buttons);
        bodyStack.setId("approval-body-" + callId);
        bodyStack.withCssClass("approval-request");
        return UiList.Item.of("approval-" + callId, "Approval required  [" + time + "]")
                .content(bodyStack);
    }}
