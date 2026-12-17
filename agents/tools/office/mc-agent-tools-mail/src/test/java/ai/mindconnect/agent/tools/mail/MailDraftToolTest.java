package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.mail.domain.MailMessage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code mail_draft}: a message into the drafts folder, or in place of a draft there — never sent. */
class MailDraftToolTest {

    private static final Instant T0 = Instant.parse("2026-12-17T08:00:00Z");

    private final MemoryMail mail = new MemoryMail().boxWithDrafts("work");
    private final MailTools tools = new MailTools(mail.accounts(), java.time.ZoneOffset.UTC);

    @Test
    void the_same_parameters_as_mail_send_and_the_draft_to_replace() {
        Map<String, Object> send = tool(MailTools.SEND).definition().parametersSchema();
        Map<String, Object> draft = tool(MailTools.DRAFT).definition().parametersSchema();

        assertThat(properties(draft).keySet()).containsExactly("account", "to", "cc", "subject", "body", "html", "id");
        assertThat(properties(draft)).containsAllEntriesOf(properties(send));
        assertThat(draft.get("required")).isEqualTo(send.get("required"));
    }

    @Test
    void a_draft_lands_in_the_drafts_folder_and_nothing_is_sent() {
        String answer = answer(Map.of("to", List.of("bob@example.com"), "subject", "Offer", "body", "Dear Bob"));

        List<MailMessage> drafts = drafts();
        assertThat(drafts).singleElement().satisfies(m -> {
            assertThat(m.subject()).isEqualTo("Offer");
            assertThat(m.body()).isEqualTo("Dear Bob");
            assertThat(m.to()).containsExactly("bob@example.com");
        });
        assertThat(answer).isEqualTo("Saved as a draft in Drafts of memory.work, to bob@example.com. Not sent. "
                + "Its id now: " + drafts.get(0).id() + ".");
        assertThat(mail.boxes.get("work").sent).isEmpty();
    }

    @Test
    void a_draft_named_by_id_is_replaced_whole_and_gets_a_new_id() {
        answer(Map.of("to", List.of("bob@example.com"), "subject", "Offer", "body", "First words"));
        String old = drafts().get(0).id();

        String answer = answer(Map.of("to", List.of("carol@example.com"), "subject", "Offer v2",
                "body", "Second words", "id", old));

        assertThat(drafts()).singleElement().satisfies(m -> {
            assertThat(m.id()).isNotEqualTo(old);
            assertThat(m.subject()).isEqualTo("Offer v2");
            assertThat(m.to()).containsExactly("carol@example.com");
            assertThat(answer).startsWith("Draft " + old + " replaced in Drafts of memory.work")
                    .endsWith("Its id now: " + m.id() + ".");
        });
        assertThat(mail.boxes.get("work").sent).isEmpty();
    }

    @Test
    void a_message_outside_the_drafts_folder_is_not_replaced() {
        String inbox = mail.deliver("work", "INBOX", "Contract", "bob@example.com", T0);

        String answer = answer(Map.of("to", List.of("bob@example.com"), "subject", "x", "body", "y", "id", inbox));

        assertThat(answer).startsWith("Error: memory.work:").contains("The draft " + inbox + " is unchanged.");
        assertThat(mail.boxes.get("work").folders.get("INBOX")).extracting(MailMessage::id).containsExactly(inbox);
        assertThat(drafts()).isEmpty();
    }

    @Test
    void a_draft_that_cannot_be_saved_leaves_the_old_one_where_it_was() {
        answer(Map.of("to", List.of("bob@example.com"), "subject", "Offer", "body", "First words"));
        String old = drafts().get(0).id();
        mail.boxes.get("work").draftsFail = true;

        String answer = answer(Map.of("to", List.of("bob@example.com"), "subject", "Offer v2", "body", "x",
                "id", old));

        assertThat(answer).startsWith("Error:").contains("refused").contains("unchanged");
        assertThat(drafts()).singleElement().satisfies(m -> {
            assertThat(m.id()).isEqualTo(old);
            assertThat(m.subject()).isEqualTo("Offer");
        });
    }

    @Test
    void a_mailbox_without_a_drafts_folder_says_so_and_sends_nothing() {
        MemoryMail plain = new MemoryMail().box("home");
        Tool tool = new MailTools(plain.accounts(), java.time.ZoneOffset.UTC).create(MailTools.DRAFT, MemoryMail.ME)
                .orElseThrow();

        String answer = answer(tool, Map.of("to", List.of("bob@example.com"), "subject", "Offer", "body", "x"));

        assertThat(answer).isEqualTo("Error: memory.home: This mailbox has no drafts folder.");
        assertThat(plain.boxes.get("home").sent).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> schema) {
        return (Map<String, Object>) schema.get("properties");
    }

    private List<MailMessage> drafts() {
        return mail.boxes.get("work").folders.get("Drafts");
    }

    private Tool tool(String name) {
        return tools.create(name, MemoryMail.ME).orElseThrow();
    }

    private String answer(Map<String, Object> arguments) {
        return answer(tool(MailTools.DRAFT), arguments);
    }

    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("call", tool.definition().name(), arguments))).text();
    }
}
