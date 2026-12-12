package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chat page's dialogs and shell: the cards of what a call asks, the settings dialog, the
 * sidebar's New chat, and removing an attachment.
 *
 * <p>The card of an approval is the one worth watching. Its three buttons differ
 * only in two query values; they are arguments, so the builder writes the query
 * and encodes the call's id.
 *
 * <p>URLs carry the bare session id value, never {@code namespace/value}.
 */
class ChatDialogActionUrlsTest {

    private static final String SESSION_VALUE = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final SessionId SESSION = SessionId.of(SESSION_VALUE);

    private static String json(Object node) throws Exception {
        return new ObjectMapper().writeValueAsString(node);
    }

    @Test
    void theThreeApprovalButtonsDifferOnlyInTheirAnswer() throws Exception {
        String out = json(InterruptionCardComponent.card(SESSION, approval("call-1", "bash", true), "{}", "12:00", null));

        String base = "/chat/api/sessions/" + SESSION_VALUE + "/interruptions/answer?interruptionId=call-1";
        assertThat(out).contains("\"url\":\"" + base + "&approved=false&remember=false\"");
        assertThat(out).contains("\"url\":\"" + base + "&approved=true&remember=false\"");
        assertThat(out).contains("\"url\":\"" + base + "&approved=true&remember=true\"");
    }

    /** Where an approval for the session would not count (an ask rule), the card does not offer it. */
    @Test
    void aToolThatAsksEveryTimeIsNotOfferedForTheSession() throws Exception {
        String out = json(InterruptionCardComponent.card(SESSION, approval("call-1", "bash", false), "{}", "12:00", null));

        assertThat(out).contains("Reject").contains("Allow once").doesNotContain("remember=true");
    }

    /** A call id with URL-significant characters must survive as one value. */
    @Test
    void theCallIdIsEncodedByTheBuilder() throws Exception {
        String out = json(InterruptionCardComponent.card(SESSION, approval("call/with space", "bash", true), "{}",
                "12:00", null));

        assertThat(out).doesNotContain("interruptionId=call/with space");
        assertThat(out).contains("interruptionId=call/with%20space&approved=");
    }

    /** A sub-agent session's request, also one in the background, says who asks. */
    @Test
    void anApprovalOfASubAgentSessionNamesThatSession() throws Exception {
        String own = json(InterruptionCardComponent.card(SESSION, approval("call-1", "bash", true), "{}", "12:00", null));
        String sub = json(InterruptionCardComponent.card(SESSION, approval("call-2", "restart_service", true), "{}",
                "12:00", "operator-1"));

        assertThat(own).contains("The agent wants to run **`bash`**.");
        assertThat(sub).contains("The sub-agent session **`operator-1`** wants to run **`restart_service`**.");
    }

    /** A question to the user is the same card with its text and a field for the reply, sent as the form's body. */
    @Test
    void aQuestionShowsItsTextAndTakesTheReplyInWords() throws Exception {
        Interruption question = new Interruption(TurnId.of("t-1"), SESSION, Interruption.USER_INPUT,
                ToolCall.of("q-1", "ask_user", Map.of("question", "Which stage?")),
                Map.of(Interruption.QUESTION, "Which stage?"), "m-1", null);

        String own = json(InterruptionCardComponent.card(SESSION, question, "{}", "12:00", null));
        String sub = json(InterruptionCardComponent.card(SESSION, question, "{}", "12:00", "operator-1"));

        assertThat(own).contains("\"id\":\"interruption-q-1-m-1\"").contains("Question  [12:00]")
                .contains("The agent asks:").contains("Which stage?")
                .contains("\"id\":\"text\",\"label\":\"Your answer\",\"fieldType\":\"TEXTAREA\"").contains("Answer")
                .contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/interruptions/answer?interruptionId=q-1\"")
                .contains("interruption-reply-q-1-m-1")
                .doesNotContain("Reject").doesNotContain("Allow once");
        assertThat(sub).contains("The sub-agent session **`operator-1`** asks:");
    }

    /** What a tool of its own kind asks has no question in words: the card shows what it asks as data. */
    @Test
    void aQuestionOfAToolsOwnKindShowsItsDetailsAndTakesAReplyInWords() throws Exception {
        Interruption handOff = new Interruption(TurnId.of("t-1"), SESSION, "hand_off",
                ToolCall.of("h-1", "ask_colleague", Map.of()), Map.of("topic", "refund"), null, null);

        String out = json(InterruptionCardComponent.card(SESSION, handOff, "{\"topic\":\"refund\"}", "12:00", null));

        assertThat(out).contains("Answer required  [12:00]").contains("**`ask_colleague`** (`hand_off`)")
                .contains("refund").contains("\"id\":\"text\",\"label\":\"Your answer\",\"fieldType\":\"TEXTAREA\"");
    }

    private static Interruption approval(String callId, String tool, boolean forSession) {
        return new Interruption(TurnId.of("t-1"), SESSION, Interruption.TOOL_APPROVAL,
                ToolCall.of(callId, tool, Map.of()), Map.of(Interruption.FOR_SESSION, forSession), null, null);
    }

    @Test
    void theSettingsDialogAppliesAndCloses() throws Exception {
        var settings = new ChatSettingsComponent(SESSION, List.of(), List.of(), null, null, null);

        String out = json(settings.render());

        assertThat(out).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/settings\"");
        assertThat(out).doesNotContain("close-dialog")
                .contains("\"op\":\"REMOVE\",\"targetId\":\"" + ChatShellComponent.DIALOG_ID + "\"");
    }

    /**
     * Three fields, and the two that left. The tool multiselect and the
     * tool-search checkbox moved behind the composer's "+", where they are
     * switches rather than a form — and the dialog says so, because one that
     * silently loses half its contents teaches people the feature was removed.
     */
    @Test
    void theSettingsDialogIsTheAgentTheModelAndThePrompt() throws Exception {
        String out = json(new ChatSettingsComponent(SESSION, List.of(), List.of(),
                "agent-default", null, "You are helpful.").render());

        // A field's id IS its form-control name, so these are the three keys
        // applySettings reads out of the payload.
        assertThat(out).contains("\"id\":\"agentId\"")
                .contains("\"id\":\"llmConfigName\"")
                .contains("\"id\":\"systemPrompt\"");
        assertThat(out)
                .as("tools are switched in the \"+\" menu now, not applied from a form")
                .doesNotContain("\"id\":\"tools\"")
                .doesNotContain("\"id\":\"toolSearch\"")
                .doesNotContain("MULTISELECT");
        assertThat(out).contains("Tools and sub-agents are switched in the composer");
    }

    /** No tabs for three fields — the second tab existed to hold the tool list. */
    @Test
    void theSettingsDialogHasNoTabs() throws Exception {
        assertThat(json(new ChatSettingsComponent(SESSION, List.of(), List.of(), null, null, null)
                .render()))
                .doesNotContain("\"type\":\"section\"");
    }

    @Test
    void removingAnAttachmentKeepsTheRowPlaceholder() throws Exception {
        String documents = json(ChatAttachmentsComponent.node(SESSION,
                ChatAttachmentsComponent.Kind.DOCUMENTS, FILES, Map.of("f-1", 3L)));
        String images = json(ChatAttachmentsComponent.node(SESSION,
                ChatAttachmentsComponent.Kind.IMAGES, FILES, Map.of("f-1", 3L)));

        assertThat(documents).contains("\"url\":\"/chat/api/sessions/" + SESSION_VALUE + "/chat-files?file={id}\"");
        assertThat(documents).doesNotContain("%7Bid%7D");
        assertThat(documents).contains("document with the next message · 3 searchable chunks");
        assertThat(images).contains("image with the next message");
    }

    /** Upload files lists the documents, Add images the pictures — never each other's. */
    @Test
    void documentsAndImagesAreListedApart() throws Exception {
        String documents = json(ChatAttachmentsComponent.node(SESSION,
                ChatAttachmentsComponent.Kind.DOCUMENTS, FILES, Map.of()));
        String images = json(ChatAttachmentsComponent.node(SESSION,
                ChatAttachmentsComponent.Kind.IMAGES, FILES, Map.of()));

        assertThat(documents).contains("a.pdf").doesNotContain("photo.png")
                .contains("\"id\":\"chat-attachments\"");
        assertThat(images).contains("photo.png").doesNotContain("a.pdf")
                .contains("\"id\":\"chat-attachments-images\"");
    }

    private static final List<SessionAttachment> FILES = List.of(
            new SessionAttachment(Optional.of("f-1"), "a.pdf", Optional.of("application/pdf"), 10, Optional.empty()),
            new SessionAttachment(Optional.of("f-2"), "photo.png", Optional.of("image/png"), 20, Optional.empty()));
}
