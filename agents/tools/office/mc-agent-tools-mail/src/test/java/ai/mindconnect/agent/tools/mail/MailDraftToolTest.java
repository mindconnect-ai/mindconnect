package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.mail.MailAccounts;
import ai.mindconnect.mail.domain.MailFile;
import ai.mindconnect.mail.domain.MailMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static ai.mindconnect.agent.tools.mail.MemoryMail.ME;
import static org.assertj.core.api.Assertions.assertThat;

/** {@code mail_draft}: a message into the drafts folder, or in place of a draft there — never sent. */
class MailDraftToolTest {

    private static final Instant T0 = Instant.parse("2026-12-17T08:00:00Z");

    @TempDir
    Path workingDirectory;

    private final MemoryMail mail = new MemoryMail().boxWithDrafts("work");

    @Test
    void the_same_parameters_as_mail_send_and_the_draft_to_replace() {
        Map<String, Object> send = tool(MailSendingTools.SEND).definition().parametersSchema();
        Map<String, Object> draft = tool(MailSendingTools.DRAFT).definition().parametersSchema();

        assertThat(properties(draft).keySet())
                .containsExactly("account", "to", "cc", "subject", "body", "html", "attachments", "id");
        assertThat(properties(draft)).containsAllEntriesOf(properties(send));
        assertThat(draft.get("required")).isEqualTo(send.get("required"));
    }

    @Test
    void a_draft_lands_in_the_drafts_folder_and_nothing_is_sent() {
        String answer = call(message("Offer", "Dear Bob"));

        assertThat(drafts()).singleElement().satisfies(m -> {
            assertThat(m.subject()).isEqualTo("Offer");
            assertThat(m.body()).isEqualTo("Dear Bob");
            assertThat(m.to()).containsExactly("bob@example.com");
            assertThat(m.cc()).containsExactly("carol@example.com");
            assertThat(answer).isEqualTo("Saved as a draft in Drafts of memory.work, to bob@example.com. Not sent. "
                    + "Its id now: " + m.id() + ".");
        });
        assertThat(mail.boxes.get("work").sent).isEmpty();
    }

    @Test
    void mail_read_shows_a_draft_with_its_copy_recipients_and_attachments() throws IOException {
        Files.writeString(workingDirectory.resolve("offer.pdf"), "%PDF-1.7");
        call(with(message("Offer", "Dear Bob"), "attachments", List.of("offer.pdf")));

        String read = call(MailTools.READ, Map.of("folder", "Drafts", "id", drafts().get(0).id()));

        assertThat(read).contains("to: bob@example.com").contains("cc: carol@example.com")
                .contains("offer.pdf").contains("Dear Bob");
    }

    @Test
    void a_draft_named_by_id_is_replaced_whole_and_gets_a_new_id() throws IOException {
        Files.writeString(workingDirectory.resolve("offer.pdf"), "%PDF-1.7");
        call(with(message("Offer", "First words"), "attachments", List.of("offer.pdf")));
        String old = drafts().get(0).id();

        String answer = call(with(message("Offer v2", "Second words"), "id", old));

        assertThat(drafts()).singleElement().satisfies(m -> {
            assertThat(m.id()).isNotEqualTo(old);
            assertThat(m.subject()).isEqualTo("Offer v2");
            // Full replacement: the file not passed again is not in the new draft.
            assertThat(m.attachments()).isEmpty();
            assertThat(answer).startsWith("Draft " + old + " (\"Offer\") replaced in Drafts of memory.work")
                    .endsWith("Its id now: " + m.id() + ".");
        });
        assertThat(mail.boxes.get("work").files).doesNotContainKey(old);
        assertThat(mail.boxes.get("work").sent).isEmpty();
    }

    @Test
    void a_long_subject_is_cut_in_the_answer() {
        call(message("x".repeat(200), "First"));
        String old = drafts().get(0).id();

        String answer = call(with(message("Short", "Second"), "id", old));

        assertThat(answer).contains("(\"" + "x".repeat(MailSendingTools.SUBJECT_IN_BRIEF) + "…\")");
    }

    @Test
    void a_message_outside_the_drafts_folder_is_not_replaced() {
        String inbox = mail.deliver("work", "INBOX", "Contract", "bob@example.com", T0);

        String answer = call(with(message("x", "y"), "id", inbox));

        assertThat(answer).startsWith("Error: memory.work:").contains("The draft " + inbox + " is unchanged.");
        assertThat(mail.boxes.get("work").folders.get("INBOX")).extracting(MailMessage::id).containsExactly(inbox);
        assertThat(drafts()).isEmpty();
    }

    @Test
    void a_draft_that_cannot_be_saved_leaves_the_old_one_where_it_was() {
        call(message("Offer", "First words"));
        String old = drafts().get(0).id();
        mail.boxes.get("work").draftsFail = true;

        String answer = call(with(message("Offer v2", "x"), "id", old));

        assertThat(answer).startsWith("Error:").contains("refused").contains("unchanged");
        assertThat(drafts()).singleElement().satisfies(m -> {
            assertThat(m.id()).isEqualTo(old);
            assertThat(m.subject()).isEqualTo("Offer");
        });
    }

    @Test
    void a_mailbox_without_a_drafts_folder_says_so_and_sends_nothing() {
        MemoryMail plain = new MemoryMail().box("home");
        String answer = text(provider(plain).create(new ToolRequest(ToolBinding.of(MailSendingTools.DRAFT), session())).orElseThrow(),
                message("Offer", "x"));

        assertThat(answer).isEqualTo("Error: memory.home: This mailbox has no drafts folder.");
        assertThat(plain.boxes.get("home").sent).isEmpty();
    }

    @Test
    void a_file_from_the_working_directory_goes_with_the_draft_and_is_named_in_the_answer() throws IOException {
        Files.createDirectories(workingDirectory.resolve("mail"));
        Files.write(workingDirectory.resolve("mail/Angebot für Bob.pdf"), new byte[]{'%', 'P', 'D', 'F'});
        Files.writeString(workingDirectory.resolve("notes.txt"), "Friday");

        String answer = call(with(message("Offer", "Dear Bob"), "attachments",
                List.of("mail/Angebot für Bob.pdf", "notes.txt")));

        String id = drafts().get(0).id();
        assertThat(mail.boxes.get("work").files.get(id)).satisfiesExactly(
                pdf -> {
                    assertThat(pdf.name()).isEqualTo("Angebot für Bob.pdf");
                    assertThat(pdf.contentType()).isEqualTo("application/pdf");
                    assertThat(pdf.data()).containsExactly('%', 'P', 'D', 'F');
                },
                text -> assertThat(text.contentType()).isEqualTo("text/plain"));
        assertThat(answer).contains(", with 2 attachments: Angebot für Bob.pdf, notes.txt. Not sent.");
    }

    @Test
    void a_file_outside_the_working_directory_is_refused_and_nothing_is_saved() {
        String answer = call(with(message("Offer", "x"), "attachments", List.of("/etc/hosts")));

        assertThat(answer).startsWith("Error:").contains("outside the allowed directories");
        assertThat(drafts()).isEmpty();
    }

    @Test
    void a_file_that_is_not_there_is_refused() {
        assertThat(call(with(message("Offer", "x"), "attachments", List.of("missing.pdf"))))
                .isEqualTo("Error: There is no file \"missing.pdf\" to attach.");
        assertThat(drafts()).isEmpty();
    }

    @Test
    void attachments_above_the_limit_are_refused_before_anything_is_read_or_saved() throws IOException {
        try (var big = new java.io.RandomAccessFile(workingDirectory.resolve("big.bin").toFile(), "rw")) {
            big.setLength(MailSendingTools.MAX_ATTACHMENT_BYTES + 1);
        }

        String answer = call(with(message("Offer", "x"), "attachments", List.of("big.bin")));

        assertThat(answer).startsWith("Error: The attachments come to 20.0 MB").contains("at most 20.0 MB")
                .contains("Nothing was sent or saved.");
        assertThat(drafts()).isEmpty();
    }

    @Test
    void without_a_working_directory_there_is_nothing_to_attach() {
        String answer = text(provider(mail).create(new ToolRequest(ToolBinding.of(MailSendingTools.DRAFT), Optional.of(ToolCallScope.detached(ME))))
                .orElseThrow(), with(message("Offer", "x"), "attachments", List.of("a.pdf")));

        assertThat(answer).startsWith("Error: This chat has no working directory");
        assertThat(drafts()).isEmpty();
    }

    @Test
    void mail_send_takes_the_same_files() throws IOException {
        Files.writeString(workingDirectory.resolve("notes.txt"), "Friday");

        call(MailSendingTools.SEND, with(message("Offer", "x"), "attachments", List.of("notes.txt")));

        assertThat(mail.boxes.get("work").sent).singleElement()
                .satisfies(sent -> assertThat(sent.attachments()).extracting(MailFile::name).containsExactly("notes.txt"));
    }

    private static Map<String, Object> message(String subject, String body) {
        return Map.of("to", List.of("bob@example.com"), "cc", List.of("carol@example.com"),
                "subject", subject, "body", body);
    }

    private static Map<String, Object> with(Map<String, Object> args, String key, Object value) {
        Map<String, Object> more = new HashMap<>(args);
        more.put(key, value);
        return more;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> schema) {
        return (Map<String, Object>) schema.get("properties");
    }

    private List<MailMessage> drafts() {
        return mail.boxes.get("work").folders.get("Drafts");
    }

    private MailToolProvider provider(MemoryMail of) {
        MailToolProvider provider = new MailToolProvider();
        provider.bind(MapToolEnvironment.builder().service(MailAccounts.class, of.accounts()).build());
        return provider;
    }

    private Optional<ToolCallScope> session() {
        return Optional.of(ToolCallScope.ofSession(ME, SessionId.of("s1"), SessionDirectories.of(workingDirectory)));
    }

    private Tool tool(String name) {
        return provider(mail).create(new ToolRequest(ToolBinding.of(name), session())).orElseThrow();
    }

    private String call(Map<String, Object> args) {
        return call(MailSendingTools.DRAFT, args);
    }

    private String call(String name, Map<String, Object> args) {
        return text(tool(name), args);
    }

    private static String text(Tool tool, Map<String, Object> args) {
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("c1", tool.definition().name(), args))).text();
    }
}
