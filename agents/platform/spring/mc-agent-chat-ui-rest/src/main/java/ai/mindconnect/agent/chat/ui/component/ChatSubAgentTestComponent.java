package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.List;
import java.util.stream.Collectors;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * Body of the "Test &lt;agent&gt;" dialog behind a sub-agent's Test button: a
 * message, Send, and — once sent — what the agent answered or why it did not.
 *
 * <p>The form stays mounted under the answer, so a tweaked message is one Send
 * away.
 */
public class ChatSubAgentTestComponent {

    /**
     * @param outcome how the test ended, in a word
     * @param text    the agent's answer, what it asked, or what went wrong
     */
    public record Result(boolean ok, String outcome, String text, long durationMs) {

        public static Result answered(String text, long durationMs) {
            return new Result(true, "✓ Answered", text, durationMs);
        }

        /** The agent asks before it goes on, which ends the test: nobody answers it here. */
        public static Result asked(List<Interruption> questions, long durationMs) {
            return new Result(false, "? Asked", questions.stream().map(Result::words).collect(Collectors.joining(" "))
                    + " A test cannot be answered, so it ended there. In a chat the agent waits for the answer.", durationMs);
        }

        public static Result failed(String message, long durationMs) {
            return new Result(false, "✗ Failed", message, durationMs);
        }

        private static String words(Interruption question) {
            return question.toolApproval()
                    .map(call -> "The agent wants to run " + call.toolName() + " " + question.runsWith() + ".")
                    .or(() -> question.question().map(asked -> "The agent asks: " + asked))
                    .orElseGet(() -> "The agent waits for an answer to " + question.call().toolName() + " "
                            + question.details() + ".");
        }
    }

    /** Stable, so Send can REPLACE it in place. */
    public static final String BODY_ID = "chat-subagent-test-body";

    public static String formId(SessionId sessionId) {
        return "chat-subagent-test-" + sessionId.value();
    }

    /**
     * @param message the message last sent, kept in the field; {@code null} for none
     * @param result  the answer to it; {@code null} before the first Send
     */
    public static UiNode node(SessionId sessionId, ManagedAgent agent, String message, Result result) {
        var form = UiForm.of(formId(sessionId), null)
                .field(UiField.textarea("message", "Message", message == null ? "" : message)
                        .asEditable().asRequired()
                        .hint("Sent to " + agent.definition().name() + " as a task of its own — its prompt, its "
                                + "model, its tools. This chat does not see it."))
                .action(UiAction.primary("send", "Send").icon("send")
                        .onClick(trigger(on(ChatUiController.class)
                                        .testSubAgent(sessionId.value(), agent.definition().name(), null, null),
                                formId(sessionId))))
                .action(UiAction.secondary("back", "Back").icon("arrow-left")
                        .onClick(trigger(on(ChatUiController.class)
                                .subAgentsDialog(sessionId.value(), null))));

        var body = UiStack.of(BODY_ID).gap(12).child(form);
        if (result != null) {
            body.child(result(result));
        }
        return body;
    }

    private static UiNode result(Result result) {
        String meta = result.outcome() + " · " + result.durationMs() + " ms";
        String text = result.text() == null || result.text().isBlank()
                ? (result.ok() ? "(empty answer)" : "(no message)")
                : result.text();
        return UiStack.of(BODY_ID + "-result")
                .<UiStack>withCssClass("chat-subagent-test-result "
                        + (result.ok() ? "chat-subagent-test-result--ok" : "chat-subagent-test-result--err"))
                .child(UiText.of(BODY_ID + "-meta", meta).<UiText>withCssClass("chat-picker-hint"))
                .child(result.ok()
                        ? UiMarkdown.of(BODY_ID + "-answer", MarkdownText.safe(text))
                        : UiText.of(BODY_ID + "-answer", text));
    }
}
