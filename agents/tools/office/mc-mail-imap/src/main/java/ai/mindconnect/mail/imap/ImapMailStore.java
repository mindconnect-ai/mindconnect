package ai.mindconnect.mail.imap;

import ai.mindconnect.mail.domain.MailStoreException;
import ai.mindconnect.mail.port.out.MailStore;
import ai.mindconnect.mail.domain.MailQuery;
import ai.mindconnect.mail.domain.MailPage;
import ai.mindconnect.mail.domain.MailFolder;
import ai.mindconnect.mail.domain.MailFile;
import ai.mindconnect.mail.domain.MailDraft;
import ai.mindconnect.mail.domain.MailBody;
import ai.mindconnect.mail.domain.MailAttachment;
import ai.mindconnect.mail.domain.MailMessage;
import ai.mindconnect.mail.domain.Location;
import ai.mindconnect.mail.domain.Outcome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A mailbox over IMAP or POP3, with SMTP for sending — the
 * {@code mc-agent-tools-email} machinery behind {@link MailStore}.
 *
 * <p><b>One connection per call, not one per store.</b> The tool module made
 * that choice for a reason that holds here too: a pooled IMAP connection has
 * to stay honest across a password change and a server that drops it while
 * idle, and a connect is a round-trip, not a session. A screen that shows a
 * folder makes one; the cost is visible and bounded.
 *
 * <p>The exception here is {@link #list}, which opens the folder once and
 * searches it twice — see there.
 */
public final class ImapMailStore implements MailStore {

    private final MailAccount account;

    public ImapMailStore(MailAccount account) {
        this.account = Objects.requireNonNull(account, "account");
    }

    @Override
    public List<MailFolder> folders() {
        try {
            List<String> names = Mailbox.folders(account);
            List<MailFolder> folders = new ArrayList<>(names.size());
            for (String name : names) {
                folders.add(MailFolder.of(name, displayName(name)));
            }
            folders.sort(inboxFirst());
            return folders;
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    /**
     * Free text is matched against subject <em>and</em> sender, which IMAP
     * cannot do in one SEARCH: its terms are ANDed. So the folder is opened
     * once and searched twice, and the two answers are merged by id — two
     * searches on one connection rather than one search that finds half of
     * what the user meant.
     */
    @Override
    public MailPage list(String folderId, int skip, int limit, MailQuery query) {
        boolean unreadOnly = query.unreadOnly();
        String search = query.search();
        String from = query.from();
        String subject = query.subject();
        java.time.Instant since = query.since();
        java.time.Instant before = query.before();
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            if (search == null) {
                // The plain case, and the only one with an exact total: SEARCH
                // answers with message numbers, so the page and how many
                // matched in all come back from one round trip.
                Mailbox.Page found = mailbox.list(MailFilter.of().unseenOnly(unreadOnly)
                        .from(from).subject(subject).since(since).before(before).build(), limit, skip);
                return MailPage.of(found.messages(), found.matching());
            }
            // IMAP ANDs its search terms, so one SEARCH for a word in both the
            // sender and the subject finds only messages that have it in both
            // — never what a person means. Two searches on one open folder,
            // merged by id.
            Map<String, MailMessage> merged = new LinkedHashMap<>();
            // The word in the subject (with the sender filter, if any), then in
            // the sender (with the subject filter); a filter on the field the
            // word already takes is checked afterwards.
            for (MailMessage message : mailbox.list(MailFilter.of().unseenOnly(unreadOnly)
                    .from(from).subject(search).since(since).before(before).build(), skip + limit, 0)
                    .messages()) {
                if (contains(message.subject(), subject)) merged.put(message.id(), message);
            }
            for (MailMessage message : mailbox.list(MailFilter.of().unseenOnly(unreadOnly)
                    .from(search).subject(subject).since(since).before(before).build(), skip + limit, 0)
                    .messages()) {
                if (contains(message.from(), from)) merged.putIfAbsent(message.id(), message);
            }
            List<MailMessage> page = merged.values().stream()
                    .sorted(Comparator.comparing(MailMessage::receivedAt,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .skip(skip)
                    .limit(limit)
                    .toList();
            // No total for a search. The two counts would double-count every
            // message that matches both halves, and finding the overlap means
            // fetching everything — which is the cost paging exists to avoid.
            // MailPage.uncounted says so, and the pager offers one more page
            // at a time instead of inventing a last one.
            return MailPage.uncounted(page);
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    /** Case-insensitive "contains", true when there is nothing to look for. */
    private static boolean contains(String text, String wanted) {
        if (wanted == null) return true;
        return text != null && text.toLowerCase(java.util.Locale.ROOT)
                .contains(wanted.toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public MailMessage read(String folderId, String messageId) {
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            return mailbox.read(messageId, MAX_BODY_CHARS);
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    /** One connection for the lot: opening one per message is what made a filtered list crawl. */
    @Override
    public List<MailMessage> read(String folderId, List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            List<MailMessage> found = new ArrayList<>();
            for (String id : messageIds) {
                try {
                    found.add(mailbox.read(id, MAX_BODY_CHARS));
                } catch (MailAccessException e) {
                    // Gone since it was listed; the others still answer.
                }
            }
            return found;
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    /** One FETCH for all the envelopes — a listing never needed the bodies. */
    @Override
    public List<MailMessage> summaries(String folderId, List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            return mailbox.summaries(messageIds);
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    @Override
    public MailBody body(String folderId, String messageId) {
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            MailText.Extract extract = mailbox.body(messageId);
            return new MailBody(extract.html(), extract.text());
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    @Override
    public List<MailAttachment> attachments(String folderId, String messageId) {
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            return mailbox.attachments(messageId).stream()
                    .map(a -> new MailAttachment(String.valueOf(a.index()), a.name(), a.contentType(), a.size()))
                    .toList();
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    @Override
    public MailFile attachment(String folderId, String messageId, String attachmentId) {
        int index;
        try {
            index = Integer.parseInt(attachmentId);
        } catch (NumberFormatException e) {
            throw new MailStoreException("There is no attachment \"" + attachmentId + "\" on that message.");
        }
        try (Mailbox mailbox = Mailbox.open(account, folderId, false)) {
            MailText.AttachedFile file = mailbox.attachment(messageId, index);
            return new MailFile(file.name(), file.contentType(), file.data());
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    @Override
    public boolean canOrganise() {
        // POP3 has one folder and no notion of moving between folders.
        return !account.isPop3();
    }

    /**
     * Both of these open the folder once and work through the ids, because
     * the one expensive part is the connection: deleting eight messages as
     * eight connections is eight IMAP handshakes for eight flag changes.
     */
    @Override
    public List<Outcome> delete(String folderId, List<String> messageIds) {
        if (!canOrganise()) {
            throw new MailStoreException("POP3 has no wastebasket to move a message to, and this "
                    + "screen deletes nothing for good. Change that mailbox to imap under Connections "
                    + "if the server offers it.");
        }
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        String trash = Mailbox.trash(account);
        if (trash == null) {
            throw new MailStoreException("This mailbox has no wastebasket folder, and this screen "
                    + "deletes nothing for good. Move the messages to a folder instead.");
        }
        // A message moved to another folder gets a new UID there, so the
        // handle is its Message-ID header — what Undo finds it by in Trash.
        List<Outcome> outcomes = new ArrayList<>(messageIds.size());
        try (Mailbox mailbox = Mailbox.open(account, folderId, true)) {
            if (mailbox.folderName().equals(trash)) {
                throw new MailStoreException("These are already in the wastebasket. Empty it in your "
                        + "mail provider's own client — this screen deletes nothing for good.");
            }
            for (String id : messageIds) {
                try {
                    String header = mailbox.messageIdHeader(id);
                    mailbox.move(id, trash);
                    outcomes.add(new Outcome.Deleted(id, header));
                } catch (NoSuchMessageException e) {
                    outcomes.add(new Outcome.Gone(id));
                } catch (MailAccessException e) {
                    outcomes.add(new Outcome.Failed(id, e.getMessage()));
                }
            }
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
        return outcomes;
    }

    @Override
    public void restore(String folderId, List<String> receipts) {
        if (receipts == null || receipts.isEmpty()) return;
        String trash = Mailbox.trash(account);
        if (trash == null) return;
        try (Mailbox mailbox = Mailbox.open(account, trash, true)) {
            String target = folderId == null || folderId.isBlank() ? "INBOX" : folderId;
            for (String header : receipts) {
                mailbox.moveByMessageIdHeader(header, target);
            }
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    /**
     * One connection for the lot, because the connection is the expensive
     * part: moving eight messages as eight connections is eight IMAP
     * handshakes for eight commands. Each id answers for itself — one that is
     * gone does not stop the seven others.
     */
    @Override
    public List<Outcome> move(String folderId, List<String> messageIds, String targetFolderId) {
        if (targetFolderId == null || targetFolderId.isBlank()) {
            throw new MailStoreException("Say which folder to move them to.");
        }
        if (!canOrganise()) {
            throw new MailStoreException("POP3 has one folder and nothing to move between. "
                    + "Change that mailbox to imap under Connections if the server offers it.");
        }
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        Location there = new Location(account.id(), targetFolderId);
        List<Outcome> outcomes = new ArrayList<>(messageIds.size());
        try (Mailbox mailbox = Mailbox.open(account, folderId, true)) {
            for (String id : messageIds) {
                try {
                    outcomes.add(new Outcome.Moved(id, there, mailbox.move(id, targetFolderId).newUid()));
                } catch (NoSuchMessageException e) {
                    outcomes.add(new Outcome.Gone(id));
                } catch (MailAccessException e) {
                    outcomes.add(new Outcome.Failed(id, e.getMessage()));
                }
            }
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
        return outcomes;
    }

    @Override
    public void setSeen(String folderId, String messageId, boolean seen) {
        if (account.isPop3()) {
            throw new MailStoreException("POP3 keeps no read flags, so this mailbox cannot mark "
                    + "a message as read. IMAP can — change the protocol on the connection if the "
                    + "server offers it.");
        }
        try (Mailbox mailbox = Mailbox.open(account, folderId, true)) {
            mailbox.setSeen(messageId, seen);
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    @Override
    public boolean canSend() {
        return account.canSend();
    }

    @Override
    public String send(MailDraft draft) {
        try {
            return MailSender.send(account, OutgoingMail.of(draft.to())
                    .cc(draft.cc())
                    .subject(draft.subject())
                    .body(draft.isHtml() ? draft.html() : draft.body())
                    .html(draft.isHtml())
                    .attachments(draft.attachments().stream()
                            .map(f -> new OutgoingMail.Attachment(f.name(), f.contentType(), f.data()))
                            .toList())
                    .build());
        } catch (MailAccessException | MailConfigurationException e) {
            throw new MailStoreException(e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        // Nothing is held: every call above opens and closes its own.
    }

    /** {@code INBOX.Gesendet} reads as "Gesendet"; the full path stays the id. */
    private static String displayName(String path) {
        int cut = Math.max(path.lastIndexOf('.'), path.lastIndexOf('/'));
        return cut < 0 || cut == path.length() - 1 ? path : path.substring(cut + 1);
    }

    private static Comparator<MailFolder> inboxFirst() {
        return Comparator.comparing((MailFolder f) -> "INBOX".equalsIgnoreCase(f.id()) ? 0 : 1)
                .thenComparing(MailFolder::name, String.CASE_INSENSITIVE_ORDER);
    }

    /**
     * How much of a body the reading pane gets. Generous — a person reads the
     * whole mail, unlike a model, which is why the tool module's default is a
     * tenth of this.
     */
    static final int MAX_BODY_CHARS = 200_000;
}
