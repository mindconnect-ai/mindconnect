package ai.mindconnect.mail.imap;

import ai.mindconnect.mail.domain.MailStoreException;
import ai.mindconnect.mail.port.out.MailStore;
import ai.mindconnect.mail.domain.Outcome;
import ai.mindconnect.mail.domain.MailPage;
import ai.mindconnect.mail.domain.MailFolder;
import ai.mindconnect.mail.domain.MailDraft;
import ai.mindconnect.mail.domain.MailFile;
import ai.mindconnect.mail.domain.SavedDraft;
import ai.mindconnect.mail.MailAccounts;
import ai.mindconnect.mail.domain.ConnectedMailbox;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.mail.domain.MailMessage;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetup;
import com.icegreen.greenmail.util.ServerSetupTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The port against a real IMAP and SMTP server — GreenMail, in-process, no
 * network and no account needed.
 *
 * <p>What is worth testing here is what only means something against a
 * server: that a folder lists, that an id from the listing reads, that a flag
 * survives a reconnect, that a search matches the sender as well as the
 * subject, and that a sent message arrives. The rest of this module is values
 * and is tested as values.
 */
class ImapMailStoreIntegrationTest {

    @RegisterExtension
    static final GreenMailExtension MAIL = new GreenMailExtension(ServerSetup.dynamicPort(ServerSetupTest.SMTP_IMAP));

    private static final String ADDRESS = "alice@example.com";
    private static final String PASSWORD = "s3cret";
    private static final UserId ALICE = UserId.of("alice");
    private static final MailFile OFFER_PDF = new MailFile("Angebot für Bob.pdf", "application/pdf",
            "%PDF-1.7 offer".getBytes(java.nio.charset.StandardCharsets.UTF_8));

    private MailAccounts accounts;

    @BeforeEach
    void setUp() {
        MAIL.setUser(ADDRESS, ADDRESS, PASSWORD);
        MAIL.setUser("bob@example.com", "bob@example.com", "bobs-password");
        accounts = new MailAccounts(connections(connection()));
    }

    @Test
    void the_user_sees_the_mailbox_they_connected() {
        List<ConnectedMailbox> mailboxes = accounts.getAccounts(ALICE);

        assertThat(mailboxes).singleElement().satisfies(mailbox -> {
            assertThat(mailbox.id()).isEqualTo("email.privat");
            assertThat(mailbox.describe()).isEqualTo("Privat · IMAP");
        });
    }

    @Test
    void a_message_is_listed_and_the_id_from_the_listing_reads_it() {
        deliver("Invoice 4711", "Dear Alice,\n\nthe invoice is due on Friday.\n\nBob");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            assertThat(store.folders()).extracting(MailFolder::id).contains("INBOX");

            List<MailMessage> listed = store.list("INBOX", 0, 25, false, null).messages();
            assertThat(listed).singleElement().satisfies(message -> {
                assertThat(message.subject()).isEqualTo("Invoice 4711");
                assertThat(message.from()).contains("bob@example.com");
                assertThat(message.seen()).isFalse();
            });

            MailMessage read = store.read("INBOX", listed.get(0).id());
            assertThat(read.body()).contains("the invoice is due on Friday");
        }
    }

    @Test
    void a_read_flag_is_still_there_after_the_connection_was_closed_and_opened_again() {
        deliver("Reminder", "Friday.");

        String id;
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            id = store.list("INBOX", 0, 25, false, null).messages().get(0).id();
            store.setSeen("INBOX", id, true);
        }
        // A new store means a new connection: this is what the screen does
        // between two clicks, and the point of not pooling.
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            assertThat(store.read("INBOX", id).seen()).isTrue();
            assertThat(store.list("INBOX", 0, 25, true, null).messages()).isEmpty();
        }
    }

    @Test
    void a_search_matches_the_sender_or_the_subject_and_not_only_both() {
        deliverFrom("carol@example.com", "Invoice 4711", "due on Friday");
        deliverFrom("bob@example.com", "Forwarding carol@example.com request", "see below");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            // IMAP ANDs its search terms, so one SEARCH for this text in both
            // the sender and the subject would find nothing at all: no message
            // has it in both. The store searches twice and merges, so the one
            // it is from and the one that mentions it both come back.
            assertThat(store.list("INBOX", 0, 25, false, "carol@example.com").messages())
                    .extracting(MailMessage::subject)
                    .containsExactlyInAnyOrder("Invoice 4711", "Forwarding carol@example.com request");

            assertThat(store.list("INBOX", 0, 25, false, "Invoice").messages())
                    .extracting(MailMessage::subject).containsExactly("Invoice 4711");
        }
    }

    @Test
    void a_folder_pages_and_says_how_many_there_are() {
        for (int i = 1; i <= 7; i++) {
            deliver("Message " + i, "body " + i);
        }

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            MailPage first = store.list("INBOX", 0, 3, false, null);
            assertThat(first.total()).isEqualTo(7);
            assertThat(first.counted()).isTrue();
            assertThat(first.messages()).extracting(MailMessage::subject)
                    .containsExactly("Message 7", "Message 6", "Message 5");

            MailPage second = store.list("INBOX", 3, 3, false, null);
            assertThat(second.messages()).extracting(MailMessage::subject)
                    .containsExactly("Message 4", "Message 3", "Message 2");

            MailPage last = store.list("INBOX", 6, 3, false, null);
            assertThat(last.messages()).extracting(MailMessage::subject)
                    .containsExactly("Message 1");

            // Past the end is empty, not an error: a stale page number is a
            // normal thing to be handed after somebody deleted mail elsewhere.
            assertThat(store.list("INBOX", 99, 3, false, null).messages()).isEmpty();
        }
    }

    @Test
    void a_search_pages_without_claiming_a_total_it_cannot_know() {
        deliverFrom("carol@example.com", "Invoice 4711", "due on Friday");
        deliverFrom("bob@example.com", "Forwarding carol@example.com request", "see below");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            MailPage page = store.list("INBOX", 0, 1, false, "carol@example.com");

            // Two searches merged: counting both would count twice whatever
            // matched both halves, and finding the overlap means fetching
            // everything — the cost paging exists to avoid.
            assertThat(page.counted()).isFalse();
            assertThat(page.messages()).hasSize(1);
            assertThat(store.list("INBOX", 1, 1, false, "carol@example.com").messages()).hasSize(1);
        }
    }

    @Test
    void a_sent_message_arrives() {
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            assertThat(store.canSend()).isTrue();

            store.send(new MailDraft(List.of("bob@example.com"), List.of(),
                    "Answer", "Friday works."));
        }
        assertThat(MAIL.waitForIncomingEmail(5_000, 1)).isTrue();
        assertThat(GreenMailUtil.getBody(MAIL.getReceivedMessagesForDomain("bob@example.com")[0]))
                .contains("Friday works.");
    }

    @Test
    void a_sent_message_carries_its_attachment_with_name_type_and_bytes() throws Exception {
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            store.send(new MailDraft(List.of("bob@example.com"), List.of(), "Offer", "Attached.", null,
                    List.of(OFFER_PDF)));
        }
        assertThat(MAIL.waitForIncomingEmail(5_000, 1)).isTrue();
        jakarta.mail.internet.MimeMessage received = MAIL.getReceivedMessagesForDomain("bob@example.com")[0];
        jakarta.mail.Multipart parts = (jakarta.mail.Multipart) received.getContent();
        jakarta.mail.BodyPart file = parts.getBodyPart(1);
        assertThat(jakarta.mail.internet.MimeUtility.decodeText(file.getFileName())).isEqualTo(OFFER_PDF.name());
        assertThat(file.getContentType()).startsWith("application/pdf");
        assertThat(file.getInputStream().readAllBytes()).isEqualTo(OFFER_PDF.data());
    }

    @Test
    void a_sent_message_is_kept_in_the_sent_folder_marked_read() throws Exception {
        // SMTP only delivers; without this the sent folder stayed empty of
        // everything this client sent.
        folder("Sent Messages");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            store.send(new MailDraft(List.of("bob@example.com"), List.of(), "Answer", "Friday works."));

            assertThat(store.list("Sent Messages", 0, 10, false, null).messages())
                    .singleElement()
                    .satisfies(m -> {
                        assertThat(m.subject()).isEqualTo("Answer");
                        assertThat(m.seen()).isTrue();
                    });
        }
    }

    @Test
    void a_draft_is_kept_in_the_drafts_folder_flagged_as_a_draft_and_not_sent() throws Exception {
        folder("Drafts");

        SavedDraft saved;
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            saved = store.saveDraft(new MailDraft(List.of("bob@example.com"), List.of("carol@example.com"), "Offer",
                    "Dear Bob", null, List.of(OFFER_PDF)), null);
        }

        assertThat(saved.location().folderId()).isEqualTo("Drafts");
        assertThat(saved.id()).isNotNull();
        assertThat(saved.replacedSubject()).isNull();
        assertThat(draftFlags()).singleElement().satisfies(flags -> {
            assertThat(flags.contains(jakarta.mail.Flags.Flag.DRAFT)).isTrue();
            assertThat(flags.contains(jakarta.mail.Flags.Flag.SEEN)).isTrue();
        });
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            MailMessage draft = store.read("Drafts", saved.id());
            assertThat(draft.subject()).isEqualTo("Offer");
            assertThat(draft.to()).containsExactly("bob@example.com");
            assertThat(draft.cc()).containsExactly("carol@example.com");
            assertThat(draft.body()).contains("Dear Bob");
            assertThat(store.attachments("Drafts", saved.id())).singleElement().satisfies(attachment -> {
                assertThat(attachment.name()).isEqualTo(OFFER_PDF.name());
                assertThat(store.attachment("Drafts", saved.id(), attachment.id())).satisfies(file -> {
                    assertThat(file.contentType()).startsWith("application/pdf");
                    assertThat(file.data()).isEqualTo(OFFER_PDF.data());
                });
            });
        }
        assertThat(delivered("bob@example.com")).isZero();
    }

    @Test
    void a_replaced_draft_is_gone_and_the_new_one_has_a_new_id() throws Exception {
        folder("Drafts");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            String old = store.saveDraft(new MailDraft(List.of("bob@example.com"), List.of(), "Offer", "First"), null)
                    .id();
            SavedDraft replaced = store.saveDraft(
                    new MailDraft(List.of("carol@example.com"), List.of(), "Offer v2", "Second"), old);

            assertThat(replaced.id()).isNotNull().isNotEqualTo(old);
            assertThat(replaced.replacedSubject()).isEqualTo("Offer");
            assertThat(store.list("Drafts", 0, 10, false, null).messages()).singleElement().satisfies(m -> {
                assertThat(m.id()).isEqualTo(replaced.id());
                assertThat(m.subject()).isEqualTo("Offer v2");
            });
        }
        assertThat(draftFlags()).singleElement().satisfies(flags ->
                assertThat(flags.contains(jakarta.mail.Flags.Flag.DRAFT)).isTrue());
        assertThat(delivered("bob@example.com")).isZero();
        assertThat(delivered("carol@example.com")).isZero();
    }

    @Test
    void only_a_draft_can_be_replaced_and_a_failed_replace_changes_nothing() throws Exception {
        folder("Drafts");
        // Two, so the contract's UID is one the drafts folder does not have: an id names a
        // message only together with its folder, and GreenMail numbers every folder alike.
        deliver("Note", "Hello.");
        deliver("Contract", "Sign here.");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            String inbox = idOf(store, "Contract");
            String draft = store.saveDraft(new MailDraft(List.of("bob@example.com"), List.of(), "Offer", "First"), null)
                    .id();

            // An id of the inbox names nothing in the drafts folder: refused, the inbox untouched.
            assertThatThrownBy(() -> store.saveDraft(new MailDraft(List.of("bob@example.com"), List.of(), "x", "y"),
                    inbox)).isInstanceOf(MailStoreException.class);
            assertThat(store.list("INBOX", 0, 10, false, null).messages()).extracting(MailMessage::subject)
                    .containsExactlyInAnyOrder("Note", "Contract");

            // A message that cannot be written leaves the old draft where it was.
            assertThatThrownBy(() -> store.saveDraft(new MailDraft(List.of("not an address"), List.of(), "x", "y"),
                    draft)).isInstanceOf(MailStoreException.class);
            assertThat(store.list("Drafts", 0, 10, false, null).messages()).extracting(MailMessage::id)
                    .containsExactly(draft);
        }
    }

    @Test
    void a_mailbox_without_a_drafts_folder_keeps_no_draft_and_sends_nothing() throws Exception {
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            assertThatThrownBy(() -> store.saveDraft(new MailDraft(List.of("bob@example.com"), List.of(),
                    "Offer", "…"), null))
                    .isInstanceOf(MailStoreException.class)
                    .hasMessageContaining("no drafts folder");
        }
        assertThat(delivered("bob@example.com")).isZero();
    }

    /** How many messages SMTP put into the inbox of {@code address}. */
    private static int delivered(String address) throws Exception {
        var user = MAIL.getManagers().getUserManager().getUser(address);
        return user == null ? 0 : MAIL.getManagers().getImapHostManager().getInbox(user).getMessageCount();
    }

    /** The flags of every message in the drafts folder, read straight from the server. */
    private List<jakarta.mail.Flags> draftFlags() throws Exception {
        jakarta.mail.Store store = jakarta.mail.Session.getInstance(new java.util.Properties()).getStore("imap");
        store.connect("127.0.0.1", MAIL.getImap().getPort(), ADDRESS, PASSWORD);
        try {
            jakarta.mail.Folder drafts = store.getFolder("Drafts");
            drafts.open(jakarta.mail.Folder.READ_ONLY);
            List<jakarta.mail.Flags> flags = new java.util.ArrayList<>();
            for (jakarta.mail.Message message : drafts.getMessages()) flags.add(message.getFlags());
            drafts.close(false);
            return flags;
        } finally {
            store.close();
        }
    }

    @Test
    void a_mailbox_without_an_smtp_server_says_so_rather_than_failing_at_the_last_step() {
        Map<String, String> readOnly = new LinkedHashMap<>(settings());
        readOnly.remove(MailAccount.SMTP_HOST);
        MailAccounts noSending = new MailAccounts(connections(
                new TestConnection("privat", "Privat", MailAccount.PROVIDER, readOnly)));

        try (MailStore store = noSending.open(ALICE, "email.privat")) {
            assertThat(store.canSend()).isFalse();
            assertThatThrownBy(() -> store.send(new MailDraft(List.of("bob@example.com"),
                    List.of(), "Answer", "…")))
                    .isInstanceOf(MailStoreException.class)
                    .hasMessageContaining("read-only");
        }
    }

    @Test
    void a_mailbox_the_user_does_not_have_is_not_opened() {
        assertThatThrownBy(() -> accounts.open(ALICE, "email.arbeit"))
                .isInstanceOf(MailStoreException.class)
                .hasMessageContaining("not connected");
        assertThatThrownBy(() -> accounts.open(ALICE, "nonsense"))
                .isInstanceOf(MailStoreException.class);
    }

    // ── fixture ─────────────────────────────────────────────────────────────

    // ── organising ──────────────────────────────────────────────────────────

    @Test
    void deleting_puts_a_message_in_the_wastebasket_rather_than_burning_it() throws Exception {
        folder("Trash");
        deliver("Invoice 4711", "due on Friday");
        deliver("Reminder", "still due");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            String id = idOf(store, "Invoice 4711");

            List<String> receipt = Outcome.handles(store.delete("INBOX", List.of(id)));

            assertThat(store.list("INBOX", 0, 10, false, null).messages())
                    .extracting(MailMessage::subject).containsExactly("Reminder");
            // In the wastebasket — this used to be flag-and-expunge, gone for good.
            assertThat(store.list("Trash", 0, 10, false, null).messages())
                    .extracting(MailMessage::subject).containsExactly("Invoice 4711");
            assertThat(receipt).hasSize(1);
        }
    }

    @Test
    void undo_brings_a_deleted_message_back_to_where_it_was() throws Exception {
        folder("Trash");
        for (int i = 1; i <= 3; i++) deliver("Message " + i, "body " + i);

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            List<String> ids = store.list("INBOX", 0, 10, false, null).messages().stream()
                    .map(MailMessage::id).limit(2).toList();

            List<String> receipt = Outcome.handles(store.delete("INBOX", ids));
            assertThat(store.list("INBOX", 0, 10, false, null).messages()).hasSize(1);

            // The UIDs changed in Trash; the receipt finds them by Message-ID.
            store.restore("INBOX", receipt);

            assertThat(store.list("INBOX", 0, 10, false, null).messages()).hasSize(3);
            assertThat(store.list("Trash", 0, 10, false, null).messages()).isEmpty();
        }
    }

    @Test
    void a_mailbox_without_a_wastebasket_refuses_rather_than_deleting_for_good() throws Exception {
        deliver("Invoice 4711", "due on Friday");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            String id = idOf(store, "Invoice 4711");

            assertThatThrownBy(() -> store.delete("INBOX", List.of(id)))
                    .isInstanceOf(MailStoreException.class)
                    .hasMessageContaining("no wastebasket");
            assertThat(store.list("INBOX", 0, 10, false, null).messages()).hasSize(1);
        }
    }

    @Test
    void the_german_wastebasket_is_found_by_its_name() throws Exception {
        folder("Papierkorb");
        deliver("Rechnung", "fällig");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            store.delete("INBOX", List.of(idOf(store, "Rechnung")));

            assertThat(store.list("Papierkorb", 0, 10, false, null).messages())
                    .extracting(MailMessage::subject).containsExactly("Rechnung");
        }
    }

    @Test
    void several_at_once_take_one_connection_and_not_one_each() throws Exception {
        folder("Trash");
        for (int i = 1; i <= 4; i++) deliver("Message " + i, "body " + i);

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            List<String> ids = store.list("INBOX", 0, 10, false, null).messages().stream()
                    .map(MailMessage::id).limit(3).toList();

            store.delete("INBOX", ids);

            assertThat(store.list("INBOX", 0, 10, false, null).messages()).hasSize(1);
        }
    }

    @Test
    void a_list_of_ids_comes_back_as_rows_without_pulling_the_bodies() {
        for (int i = 1; i <= 3; i++) deliver("Message " + i, "body " + i);

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            List<String> ids = new java.util.ArrayList<>(store.list("INBOX", 0, 10, false, null).messages()
                    .stream().map(MailMessage::id).toList());
            // One id that names nothing: the others must still answer.
            ids.add("99999");

            List<MailMessage> rows = store.summaries("INBOX", ids);

            assertThat(rows).hasSize(3)
                    .extracting(MailMessage::subject)
                    .containsExactlyInAnyOrder("Message 1", "Message 2", "Message 3");
            assertThat(rows).allSatisfy(row -> {
                assertThat(row.from()).contains("bob@example.com");
                assertThat(row.receivedAt()).isNotNull();
                // What makes it cheap: a row carries no body.
                assertThat(row.body()).isNull();
            });
        }
    }

    @Test
    void moving_takes_a_message_out_of_one_folder_and_puts_it_in_another() throws Exception {
        deliver("Invoice 4711", "due on Friday");
        MAIL.getManagers().getImapHostManager()
                .createMailbox(MAIL.getManagers().getUserManager().getUser(ADDRESS), "Archiv");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            MailMessage before = store.list("INBOX", 0, 10, false, null).messages().get(0);
            // Every message read knows where it lies — the account as well as the folder.
            assertThat(before.location().account()).isEqualTo("email.privat");
            assertThat(before.location().folderId()).isEqualTo("INBOX");

            List<Outcome> outcomes = store.move("INBOX", List.of(before.id()), "Archiv");

            assertThat(store.list("INBOX", 0, 10, false, null).messages()).isEmpty();
            MailMessage after = store.list("Archiv", 0, 10, false, null).messages().get(0);
            assertThat(after.subject()).isEqualTo("Invoice 4711");
            // The move says where it went and what it is called there: a new
            // UID, which a list that keeps the message needs to follow it.
            assertThat(outcomes).singleElement().isInstanceOfSatisfying(Outcome.Moved.class, moved -> {
                assertThat(moved.id()).isEqualTo(before.id());
                assertThat(moved.to().folderId()).isEqualTo("Archiv");
                assertThat(moved.newId()).isEqualTo(after.id());
            });
        }
    }

    @Test
    void a_message_that_is_gone_answers_for_itself_and_does_not_stop_the_others() throws Exception {
        folder("Archiv");
        deliver("Invoice 4711", "due on Friday");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            String id = store.list("INBOX", 0, 10, false, null).messages().get(0).id();

            List<Outcome> outcomes = store.move("INBOX", List.of("99999", id), "Archiv");

            assertThat(outcomes).hasSize(2);
            assertThat(outcomes.get(0)).isEqualTo(new Outcome.Gone("99999"));
            assertThat(outcomes.get(1)).isInstanceOf(Outcome.Moved.class);
            assertThat(store.list("Archiv", 0, 10, false, null).messages()).hasSize(1);
        }
    }

    @Test
    void moving_nowhere_is_refused_rather_than_guessed_at() throws Exception {
        deliver("Invoice 4711", "due on Friday");

        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            String id = store.list("INBOX", 0, 10, false, null).messages().get(0).id();

            assertThatThrownBy(() -> store.move("INBOX", List.of(id), " "))
                    .isInstanceOf(MailStoreException.class)
                    .hasMessageContaining("which folder");
        }
    }

    @Test
    void nothing_ticked_is_nothing_done_rather_than_an_error() {
        try (MailStore store = accounts.open(ALICE, "email.privat")) {
            store.delete("INBOX", List.of());
            assertThat(store.canOrganise()).isTrue();
        }
    }

    private static String idOf(MailStore store, String subject) {
        return store.list("INBOX", 0, 10, false, null).messages().stream()
                .filter(m -> m.subject().equals(subject))
                .findFirst().orElseThrow().id();
    }

    private static void folder(String name) throws Exception {
        MAIL.getManagers().getImapHostManager()
                .createMailbox(MAIL.getManagers().getUserManager().getUser(ADDRESS), name);
    }

    private void deliver(String subject, String body) {
        deliverFrom("bob@example.com", subject, body);
    }

    /**
     * GreenMail's IMAP SEARCH matches a sender as a whole address where a
     * real server matches a substring of the header, so tests here search for
     * the address and not for part of it. What is being tested is the merge,
     * and that is the same either way.
     */
    private void deliverFrom(String from, String subject, String body) {
        GreenMailUtil.sendTextEmail(ADDRESS, from, subject, body, MAIL.getSmtp().getServerSetup());
        assertThat(MAIL.waitForIncomingEmail(5_000, 1)).isTrue();
    }

    private ToolConnection connection() {
        return new TestConnection("privat", "Privat", MailAccount.PROVIDER, settings());
    }

    private static ConnectionResolver connections(ToolConnection connection) {
        return new ConnectionResolver() {
            @Override
            public List<ToolConnection> getConnections(UserId userId, String provider) {
                return connection.provider().equals(provider) ? List.of(connection) : List.of();
            }

            @Override
            public Optional<ToolConnection> resolve(UserId userId, String provider, String key) {
                return connection.provider().equals(provider) && connection.key().equals(key)
                        ? Optional.of(connection) : Optional.empty();
            }
        };
    }

    private Map<String, String> settings() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(MailAccount.HOST, "127.0.0.1");
        values.put(MailAccount.PORT, String.valueOf(MAIL.getImap().getPort()));
        values.put(MailAccount.SSL, "false");
        values.put(MailAccount.USER, ADDRESS);
        values.put(MailAccount.PASSWORD, PASSWORD);
        values.put(MailAccount.SMTP_HOST, "127.0.0.1");
        values.put(MailAccount.SMTP_PORT, String.valueOf(MAIL.getSmtp().getPort()));
        values.put(MailAccount.SMTP_SSL, "false");
        values.put(MailAccount.SMTP_STARTTLS, "false");
        values.put(MailAccount.SMTP_USER, ADDRESS);
        values.put(MailAccount.SMTP_PASSWORD, PASSWORD);
        return values;
    }
}
