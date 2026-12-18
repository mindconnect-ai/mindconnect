package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.mail.MailAccounts;
import ai.mindconnect.mail.domain.MailFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static ai.mindconnect.agent.tools.mail.MemoryMail.ME;
import static org.assertj.core.api.Assertions.assertThat;

/** The attachment tools and what mail_read says about attachments, over mailboxes in memory. */
class MailAttachmentToolsTest {

    /** Stands in for Tika: reads a "PDF" as the text after its header. */
    private static final DocumentTextReader PDF_READER = new DocumentTextReader() {
        @Override public boolean canRead(String contentType) {
            return contentType.startsWith("application/pdf");
        }

        @Override public Optional<String> read(String url, String contentType, InputStream body) throws IOException {
            String raw = new String(body.readAllBytes(), StandardCharsets.UTF_8);
            return raw.startsWith("%PDF-") ? Optional.of(raw.substring(raw.indexOf('\n') + 1)) : Optional.empty();
        }
    };

    @TempDir
    Path workingDirectory;

    private final MemoryMail mail = new MemoryMail().box("work");
    private String message;

    @BeforeEach
    void deliver() {
        message = mail.deliver("work", "INBOX", "Invoice", "billing@example.com", Instant.parse("2026-12-01T10:00:00Z"));
        mail.attach("work", "INBOX", message, file("notes.txt", "text/plain; charset=UTF-8", "Pay by Friday."));
        mail.attach("work", "INBOX", message, file("invoice.pdf", "application/pdf", "%PDF-1.7\nTotal: CHF 120.00"));
        mail.attach("work", "INBOX", message, file("page.html", "text/html",
                "<html><body><p>Hello <b>Alice</b></p><script>x()</script></body></html>"));
        mail.attach("work", "INBOX", message, new MailFile("photo.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G'}));
        mail.attach("work", "INBOX", message, file("huge.zip", "application/zip", "PK"), 150_000_000L);
    }

    private static MailFile file(String name, String type, String content) {
        return new MailFile(name, type, content.getBytes(StandardCharsets.UTF_8));
    }

    private MailToolProvider provider() {
        MailToolProvider provider = new MailToolProvider();
        provider.bind(MapToolEnvironment.builder()
                .service(MailAccounts.class, mail.accounts())
                .service(DocumentTextReader.class, PDF_READER)
                .build());
        return provider;
    }

    private String call(String tool, Optional<ToolCallScope> scope, Map<String, Object> args) {
        // Through the Tool a turn runs: mail_attachment_fetch comes wrapped, as it needs approval.
        return ((ToolOutput.Completed) provider().create(new ToolRequest(ToolBinding.of(tool), scope)).orElseThrow()
                .execute(ToolCall.of("c1", tool, args))).text();
    }

    private Optional<ToolCallScope> session() {
        return Optional.of(ToolCallScope.ofSession(ME, SessionId.of("s1"), SessionDirectories.of(workingDirectory)));
    }

    private String read(String attachmentId) {
        return call("mail_attachment_read", session(), Map.of("id", message, "attachment_id", attachmentId));
    }

    @Test
    void mail_read_lists_the_attachments_the_store_knows_with_their_ids() {
        String read = call("mail_read", session(), Map.of("id", message));

        // The message names none (as at Graph); the store is asked.
        assertThat(read).contains("attachments:")
                .contains("- id 0 · notes.txt · text/plain; charset=UTF-8 · 14 B")
                .contains("- id 1 · invoice.pdf · application/pdf")
                .contains("- id 4 · huge.zip · application/zip · 143.1 MB")
                .doesNotContain("attachments: yes");
    }

    @Test
    void a_text_attachment_is_read_as_it_is() {
        assertThat(read("0")).contains("notes.txt").endsWith("Pay by Friday.");
    }

    @Test
    void a_pdf_is_read_through_the_document_reader() {
        assertThat(read("1")).contains("invoice.pdf").endsWith("Total: CHF 120.00");
    }

    @Test
    void html_is_reduced_to_its_words_as_a_mail_body_is() {
        assertThat(read("2")).endsWith("Hello Alice").doesNotContain("<b>").doesNotContain("x()");
    }

    @Test
    void an_attachment_without_text_points_to_fetch() {
        assertThat(read("3")).doesNotStartWith("Error").contains("photo.png").contains("no text")
                .contains("mail_attachment_fetch");
    }

    @Test
    void the_text_is_cut_at_max_chars() {
        mail.attach("work", "INBOX", message, file("long.csv", "text/csv", "a;b\n".repeat(1000)));

        String read = call("mail_attachment_read", session(), Map.of("id", message, "attachment_id", "5", "max_chars", 200));

        assertThat(read).contains("[… cut at 200 characters]");
    }

    @Test
    void an_attachment_that_is_not_there_is_refused_with_the_ones_that_are() {
        assertThat(read("9")).startsWith("Error:").contains("no attachment \"9\"").contains("0 (notes.txt)");
    }

    @Test
    void an_attachment_above_100_mb_is_refused_before_it_is_fetched() {
        assertThat(read("4")).startsWith("Error:").contains("huge.zip").contains("larger than 100 MB");
        assertThat(call("mail_attachment_fetch", session(), Map.of("id", message, "attachment_id", "4")))
                .startsWith("Error:").contains("larger than 100 MB");
        assertThat(workingDirectory.resolve("mail")).doesNotExist();
    }

    @Test
    void fetch_writes_the_attachment_into_the_working_directory_and_names_the_document_tools() throws IOException {
        String fetched = call("mail_attachment_fetch", session(), Map.of("id", message, "attachment_id", "1"));

        assertThat(fetched).contains("mail/invoice.pdf").contains("document_outline").contains("document_read")
                .contains("document_grep").contains("file_read");
        assertThat(Files.readString(workingDirectory.resolve("mail/invoice.pdf"))).startsWith("%PDF-1.7");
    }

    @Test
    void fetch_takes_a_path_inside_the_working_directory_only() throws IOException {
        assertThat(call("mail_attachment_fetch", session(),
                Map.of("id", message, "attachment_id", "0", "path", "in/notes.txt"))).contains("in/notes.txt");
        assertThat(Files.readString(workingDirectory.resolve("in/notes.txt"))).isEqualTo("Pay by Friday.");

        assertThat(call("mail_attachment_fetch", session(),
                Map.of("id", message, "attachment_id", "0", "path", "/etc/notes.txt")))
                .startsWith("Error:").contains("outside the allowed directories");
    }

    @Test
    void fetch_without_a_working_directory_is_refused() {
        assertThat(call("mail_attachment_fetch", Optional.of(ToolCallScope.detached(ME)),
                Map.of("id", message, "attachment_id", "0")))
                .isEqualTo("Error: " + MailAttachmentTools.NO_WORKSPACE);
    }

    @Test
    void a_charset_named_in_the_content_type_is_honoured() {
        assertThat(MailAttachmentTools.charset("text/plain; charset=\"ISO-8859-1\"")).isEqualTo(StandardCharsets.ISO_8859_1);
        assertThat(MailAttachmentTools.charset("text/plain; charset=nonsense")).isEqualTo(StandardCharsets.UTF_8);
        assertThat(MailAttachmentTools.charset("text/plain")).isEqualTo(StandardCharsets.UTF_8);
        assertThat(MailAttachmentTools.localName("../a/b.pdf")).isEqualTo(".._a_b.pdf");
    }
}
