package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.WorkspaceEntry;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.mail.MailAccounts;
import ai.mindconnect.mail.domain.ConnectedMailbox;
import ai.mindconnect.mail.domain.Location;
import ai.mindconnect.mail.domain.MailDraft;
import ai.mindconnect.mail.domain.MailFile;
import ai.mindconnect.mail.domain.MailStoreException;
import ai.mindconnect.mail.domain.SavedDraft;
import ai.mindconnect.mail.index.MailIndex;
import ai.mindconnect.mail.port.out.MailStore;

import java.io.IOException;
import java.net.URLConnection;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static ai.mindconnect.agent.tools.mail.OfficeTool.*;

/**
 * The tools that write a message: {@code mail_send} sends it, {@code mail_draft} keeps it in the
 * drafts folder. Same parameters, same {@link MailDraft} — with the files a call names read from
 * the session's working directory, as file_read reads them.
 */
final class MailSendingTools {

    static final String SEND = "mail_send";
    static final String DRAFT = "mail_draft";

    static final Set<String> NAMES = Set.of(SEND, DRAFT);

    /** All files one message takes along, together; above this a call is refused before anything is built. */
    static final long MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024;

    static final int SUBJECT_IN_BRIEF = 80;

    private final MailAccounts mail;
    /** The window index, when the host has one: a saved draft changes the drafts folder's window. */
    private final MailIndex index;
    private final Workspace workspace;

    MailSendingTools(MailAccounts mail, MailIndex index, Workspace workspace) {
        this.mail = mail;
        this.index = index;
        this.workspace = workspace;
    }

    /** The tool of this name for {@code user}; the scope and the binding say where attachments are read. */
    Optional<Tool> create(String name, UserId user, ToolBinding binding, Optional<ToolCallScope> caller) {
        Accounts<ConnectedMailbox> accounts = MailTools.accounts(mail, user);
        return Optional.ofNullable(switch (name) {
            case SEND -> send(user, accounts, binding, caller);
            case DRAFT -> draft(user, accounts, binding, caller);
            default -> null;
        });
    }

    private Tool send(UserId user, Accounts<ConnectedMailbox> accounts, ToolBinding binding,
                      Optional<ToolCallScope> caller) {
        return new OfficeTool(SEND,
                "Send an e-mail from one of the user's mailboxes. It leaves at once and cannot be called "
                        + "back — write exactly what the user asked for.",
                parameters(accounts),
                args -> {
                    ConnectedMailbox box = accounts.one(args);
                    MailDraft draft = message(args, binding, caller);
                    try (MailStore store = mail.open(user, box.id())) {
                        if (!store.canSend()) throw new Refused(box.id() + " cannot send mail.");
                        store.send(draft);
                    }
                    return "Sent from " + box.id() + " to " + draft.toLine() + attached(draft) + ".";
                });
    }

    private Tool draft(UserId user, Accounts<ConnectedMailbox> accounts, ToolBinding binding,
                       Optional<ToolCallScope> caller) {
        return new OfficeTool(DRAFT,
                "Save an e-mail as a draft in the drafts folder of one of the user's mailboxes, without "
                        + "sending it. The user reads, changes and sends it from their own mail client. With "
                        + "\"id\" the new draft replaces that one whole: what is not given here is gone — cc, "
                        + "attachments not passed again, and formatting, which " + MailTools.READ + " gives back as text "
                        + "only, unless html is passed again. So " + MailTools.READ + " the draft first when only part "
                        + "of it should change, and " + MailAttachmentTools.FETCH + " its attachments to pass "
                        + "them again. A replaced draft gets a new id.",
                parameters(accounts, "id", string("The id of a draft in the drafts folder — from "
                        + MailTools.LIST + " of that folder, not of another — to replace it. Omit it for a new draft.")),
                args -> {
                    ConnectedMailbox box = accounts.one(args);
                    MailDraft draft = message(args, binding, caller);
                    String replaced = str(args, "id");
                    SavedDraft saved;
                    try (MailStore store = mail.open(user, box.id())) {
                        saved = store.saveDraft(draft, replaced);
                    } catch (MailStoreException e) {
                        throw new Refused(box.id() + ": " + e.getMessage()
                                + (replaced == null ? "" : " The draft " + replaced + " is unchanged."));
                    }
                    String folder = saved.location().folderId();
                    // The window would go on listing a replaced draft, and not list the new one.
                    Location draftFolder = new Location(box.id(), folder);
                    forget(user, draftFolder);
                    return (replaced == null ? "Saved as a draft"
                                    : "Draft " + replaced + " (\"" + subjectInBrief(saved.replacedSubject()) + "\") replaced")
                            + " in " + folder + " of " + box.id() + ", to " + draft.toLine() + attached(draft)
                            + ". Not sent. " + (saved.id() == null ? "Its id: list " + folder + " to find it."
                                    : "Its id now: " + saved.id() + ".");
                });
    }

    /** A subject as a result names it: cut where a long one would crowd out the sentence. */
    static String subjectInBrief(String subject) {
        if (subject == null) return "";
        return subject.length() > SUBJECT_IN_BRIEF ? subject.substring(0, SUBJECT_IN_BRIEF) + "…" : subject;
    }

    /**
     * The parameters of {@code mail_send} and {@code mail_draft}: one message, as the user would
     * write it, and {@code more} after it.
     */
    static Map<String, Object> parameters(Accounts<ConnectedMailbox> accounts, Object... more) {
        Map<String, Object> properties = props(
                "account", MailTools.account(accounts, false),
                "to", strings("Recipient addresses."),
                "cc", strings("Addresses in copy."),
                "subject", string("The subject line."),
                "body", string("The text of the message."),
                "html", string("The same message as simple HTML, when it should be formatted."),
                "attachments", strings("Files to attach: paths in your working directory, as file_read takes "
                        + "them — a file you wrote, or one " + MailAttachmentTools.FETCH + " copied out of a mail. "
                        + "At most " + bytes(MAX_ATTACHMENT_BYTES) + " together."));
        properties.putAll(props(more));
        return object(properties, "to", "subject", "body");
    }

    MailDraft message(Map<String, Object> args, ToolBinding binding, Optional<ToolCallScope> caller) {
        List<String> to = list(args, "to");
        if (to.isEmpty()) throw new Refused("\"to\" needs at least one address.");
        return new MailDraft(to, list(args, "cc"), required(args, "subject"), required(args, "body"),
                str(args, "html"), attachments(list(args, "attachments"), binding, caller));
    }

    /**
     * The files a call names, read from the session's working directory through its roots — a path
     * outside them is refused as file_read refuses it — and refused together above
     * {@link #MAX_ATTACHMENT_BYTES}, before any is read.
     */
    private List<MailFile> attachments(List<String> paths, ToolBinding binding, Optional<ToolCallScope> caller) {
        if (paths.isEmpty()) return List.of();
        WorkspaceFiles here = workspace.files(caller, binding)
                .orElseThrow(() -> new Refused("This chat has no working directory, so there is no file to attach. "
                        + "Nothing was sent or saved."));
        List<Path> files = new ArrayList<>();
        long total = 0;
        for (String named : paths) {
            Path path = here.roots().resolve(named).orElseThrow(() -> new Refused(
                    here.roots().outsideError(named).replaceFirst("^Error: ", "")));
            WorkspaceEntry entry;
            try {
                entry = here.stat(path).filter(WorkspaceEntry::regularFile)
                        .orElseThrow(() -> new Refused("There is no file \"" + named + "\" to attach."));
            } catch (IOException e) {
                throw new Refused("Could not look at \"" + named + "\": " + e.getMessage());
            }
            total += entry.size();
            files.add(path);
        }
        if (total > MAX_ATTACHMENT_BYTES) {
            throw new Refused("The attachments come to " + bytes(total) + "; a mail from here takes at most "
                    + bytes(MAX_ATTACHMENT_BYTES) + ". Nothing was sent or saved.");
        }
        List<MailFile> read = new ArrayList<>();
        for (Path path : files) {
            String name = path.getFileName().toString();
            try {
                read.add(new MailFile(name, URLConnection.guessContentTypeFromName(name), here.readAllBytes(path)));
            } catch (IOException e) {
                throw new Refused("Could not read \"" + here.roots().display(path) + "\": " + e.getMessage());
            }
        }
        return read;
    }

    /** ", with 2 attachments: a.pdf, b.png" — what leaves with the message, named; nothing for none. */
    static String attached(MailDraft draft) {
        List<MailFile> files = draft.attachments();
        if (files.isEmpty()) return "";
        return ", with " + (files.size() == 1 ? "1 attachment: " : files.size() + " attachments: ")
                + String.join(", ", files.stream().map(MailFile::name).toList());
    }

    /**
     * The drafts folder's window, forgotten: it would go on listing a replaced draft and not list
     * the new one. The next look compares with the provider.
     */
    private void forget(UserId user, Location draftFolder) {
        if (index == null) return;
        try {
            index.forget(user, draftFolder);
        } catch (RuntimeException e) {
            // Nothing more to do; the window compares with the provider on its own.
        }
    }
}
