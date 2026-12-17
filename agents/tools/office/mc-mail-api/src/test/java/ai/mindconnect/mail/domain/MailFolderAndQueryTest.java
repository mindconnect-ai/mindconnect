package ai.mindconnect.mail.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailFolderAndQueryTest {

    private static final Instant NOON = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void the_inbox_is_the_folder_called_inbox_else_the_first() {
        assertThat(MailFolder.inboxId(List.of(MailFolder.of("Archiv", "Archiv"), MailFolder.of("AAMk", "Inbox"))))
                .isEqualTo("AAMk");
        assertThat(MailFolder.inboxId(List.of(MailFolder.of("AAMk", "Posteingang"), MailFolder.of("Sent", "Sent"))))
                .isEqualTo("AAMk");
        assertThat(MailFolder.inboxId(List.of())).isEqualTo("INBOX");
    }

    @Test
    void a_query_matches_by_flag_time_sender_subject_and_word() {
        MailMessage message = message("Invoice 42", "carol@example.com", NOON, false, "please pay");

        assertThat(MailQuery.all().matches(message)).isTrue();
        assertThat(new MailQuery(true, null, null, null, null, null).matches(message)).isTrue();
        assertThat(new MailQuery(false, null, "CAROL", "invoice", NOON, NOON.plusSeconds(1)).matches(message)).isTrue();
        assertThat(new MailQuery(false, null, null, null, NOON.plusSeconds(1), null).matches(message)).isFalse();
        assertThat(new MailQuery(false, null, null, null, null, NOON).matches(message)).isFalse();
        assertThat(MailQuery.of(false, "pay").matches(message)).as("in the body").isTrue();
        assertThat(MailQuery.of(false, "bob").matches(message)).isFalse();
        assertThat(new MailQuery(true, null, null, null, null, null)
                .matches(message("Read", "x", NOON, true, null))).isFalse();
    }

    @Test
    void newest_first_puts_a_message_without_a_date_last() {
        List<MailMessage> messages = new ArrayList<>(List.of(message("old", "x", NOON, false, null),
                message("none", "x", null, false, null), message("new", "x", NOON.plusSeconds(60), false, null)));
        messages.sort(MailMessage.NEWEST_FIRST);
        assertThat(messages).extracting(MailMessage::subject).containsExactly("new", "old", "none");
    }

    private static MailMessage message(String subject, String from, Instant at, boolean seen, String body) {
        return new MailMessage(subject, new Location("acct", "INBOX"), subject, from, List.of(), List.of(), at, seen, false,
                List.of(), body, false);
    }
}
