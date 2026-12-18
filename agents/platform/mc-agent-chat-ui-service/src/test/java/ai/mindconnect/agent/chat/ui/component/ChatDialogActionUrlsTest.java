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
 * Chat UI tests: the URLs behind the chat's dialogs, interruption cards, New chat and attachment removal, built
 * from the bare session id; dialogs close on the client.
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

        String base = "/chat/sessions/" + SESSION_VALUE + "/interruptions/answer?interruptionId=call-1";
        assertThat(out).contains("\"url\":\"" + base + "&approved=false&remember=false\"");
        assertThat(out).contains("\"url\":\"" + base + "&approved=true&remember=false\"");
        assertThat(out).contains("\"url\":\"" + base + "&approved=true&remember=true\"");
    }

    @Test
    void aToolThatAsksEveryTimeIsNotOfferedForTheSession() throws Exception {
        String out = json(InterruptionCardComponent.card(SESSION, approval("call-1", "bash", false), "{}", "12:00", null));

        assertThat(out).contains("Reject").contains("Allow once").doesNotContain("remember=true");
    }

    @Test
    void theCallIdIsEncodedByTheBuilder() throws Exception {
        String out = json(InterruptionCardComponent.card(SESSION, approval("call/with space", "bash", true), "{}",
                "12:00", null));

        assertThat(out).doesNotContain("interruptionId=call/with space");
        assertThat(out).contains("interruptionId=call%2Fwith%20space&approved=");
    }

    @Test
    void anApprovalOfASubAgentSessionNamesThatSession() throws Exception {
        String own = json(InterruptionCardComponent.card(SESSION, approval("call-1", "bash", true), "{}", "12:00", null));
        String sub = json(InterruptionCardComponent.card(SESSION, approval("call-2", "restart_service", true), "{}",
                "12:00", "operator-1"));

        assertThat(own).contains("The agent wants to run **`bash`**.");
        assertThat(sub).contains("The sub-agent session **`operator-1`** wants to run **`restart_service`**.");
    }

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
                .contains("\"url\":\"/chat/sessions/" + SESSION_VALUE + "/interruptions/answer?interruptionId=q-1\"")
                .contains("interruption-reply-q-1-m-1")
                .doesNotContain("Reject").doesNotContain("Allow once");
        assertThat(sub).contains("The sub-agent session **`operator-1`** asks:");
    }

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

        assertThat(out).contains("\"url\":\"/chat/sessions/" + SESSION_VALUE + "/settings\"");
        assertThat(out).doesNotContain("close-dialog")
                .contains("\"op\":\"REMOVE\",\"targetId\":\"" + ChatShellComponent.DIALOG_ID + "\"");
    }

    @Test
    void theSettingsDialogIsTheAgentTheModelAndThePrompt() throws Exception {
        String out = json(new ChatSettingsComponent(SESSION, List.of(), List.of(),
                "agent-default", null, "You are helpful.").render());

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

        assertThat(documents).contains("\"url\":\"/chat/sessions/" + SESSION_VALUE + "/chat-files?name={id}\"");
        assertThat(documents).doesNotContain("%7Bid%7D");
        assertThat(documents).contains("document with the next message · 3 searchable chunks");
        assertThat(images).contains("image with the next message");
    }

    @Test
    void aDocumentNotIndexedIsReadByTheAgentInsteadOfSearched() throws Exception {
        List<SessionAttachment> unindexed = List.of(new SessionAttachment(Optional.of("f-3"), "b.pdf",
                Optional.of("application/pdf"), 10, Optional.of("/home/b.pdf"), false));

        assertThat(json(ChatAttachmentsComponent.node(SESSION, ChatAttachmentsComponent.Kind.DOCUMENTS, unindexed,
                Map.of()))).contains("document with the next message · file the agent reads")
                .doesNotContain("searchable");
    }

    @Test
    void theDropZoneSaysWhetherTheAgentAlsoSearchesWhatIsAttached() {
        assertThat(ChatAttachmentsComponent.attachZone(SESSION, false, false).getDropText())
                .isEqualTo("Attach files (the agent can read them)");
        assertThat(ChatAttachmentsComponent.attachZone(SESSION, false, true).getDropText())
                .isEqualTo("Attach files (the agent can read and search them)");
    }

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
            new SessionAttachment(Optional.of("f-1"), "a.pdf", Optional.of("application/pdf"), 10, Optional.empty(), true),
            new SessionAttachment(Optional.of("f-2"), "photo.png", Optional.of("image/png"), 20, Optional.empty(), false));
}
