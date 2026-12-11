package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.mail.MailAccounts;
import ai.mindconnect.mail.domain.ConnectedMailbox;
import ai.mindconnect.mail.domain.MailAttachment;
import ai.mindconnect.mail.domain.MailBody;
import ai.mindconnect.mail.domain.MailFile;
import ai.mindconnect.mail.port.out.MailStore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static ai.mindconnect.agent.tools.mail.OfficeTool.*;

/**
 * The attachments of a message, for the model: {@code mail_attachment_read} gives the text
 * of one, {@code mail_attachment_fetch} puts the file into the session's working directory,
 * where the file and document tools open what has no text to read here.
 *
 * <p>Text, CSV and the like are read as they are, HTML reduced to its words as a mail body
 * is; a PDF, a Word file and the other documents go to the {@link DocumentTextReader}s the
 * host has — the ones {@code web_read} reads with. Both tools run on the same
 * {@link MailStore#attachments}/{@link MailStore#attachment} every mailbox kind implements.
 */
final class MailAttachmentTools {

    static final String READ = "mail_attachment_read";
    static final String FETCH = "mail_attachment_fetch";

    static final Set<String> NAMES = Set.of(READ, FETCH);

    static final int DEFAULT_CHARS = 20_000;
    static final int MAX_CHARS = 100_000;

    /** The largest attachment either tool takes. */
    static final long MAX_BYTES = 100_000_000;

    /** Where a fetched attachment goes when no path is given. */
    static final String FETCHED = "mail";

    /** What fetch says when the chat has no working directory to put the file in. */
    static final String NO_WORKSPACE = "This chat has no working directory, so there is nowhere to put the file. "
            + READ + " gives you its text instead.";

    private final MailAccounts mail;
    private final DocumentTextReader reader;
    private final Workspace workspace;

    MailAttachmentTools(MailAccounts mail, DocumentTextReader reader, Workspace workspace) {
        this.mail = mail;
        this.reader = reader;
        this.workspace = workspace;
    }

    /** The tool of this name for {@code user}; fetch reaches the session's workspace through the scope. */
    Optional<Tool> create(String name, UserId user, ToolBinding binding, Optional<ToolCallScope> caller) {
        Accounts<ConnectedMailbox> accounts = MailTools.accounts(mail, user);
        return Optional.ofNullable(switch (name) {
            case READ -> read(user, accounts);
            case FETCH -> fetch(user, accounts, binding, caller);
            default -> null;
        });
    }

    private Tool read(UserId user, Accounts<ConnectedMailbox> accounts) {
        return new OfficeTool(READ,
                "Read the text of one attachment of a message: text, CSV and HTML as they are, PDF, Word, "
                        + "Excel and other documents converted. An image or a scan has no text here; use "
                        + FETCH + " for those.",
                object(props(
                        "account", MailTools.account(accounts, false),
                        "folder", string("The folder the message was listed in; the inbox when omitted."),
                        "id", string("The message id from " + MailTools.LIST + "."),
                        "attachment_id", string("The attachment id from " + MailTools.READ + "."),
                        "max_chars", integer("How much of the text, at most " + MAX_CHARS
                                + " (default " + DEFAULT_CHARS + ").")), "id", "attachment_id"),
                args -> {
                    int max = Math.max(200, number(args, "max_chars", DEFAULT_CHARS, MAX_CHARS));
                    MailFile file = file(user, accounts, args);
                    Optional<String> text = text(file);
                    if (text.isEmpty()) {
                        return "\"" + file.name() + "\" (" + file.contentType() + ", " + bytes(file.size())
                                + ") has no text to read here — an image, a scan or another binary file. "
                                + FETCH + " puts it into your working directory, where other tools can open it.";
                    }
                    return "Attachment \"" + file.name() + "\" (" + file.contentType() + ", " + bytes(file.size())
                            + "):\n\n" + cut(text.get(), max);
                });
    }

    /**
     * An attachment into the working directory, where the file and document tools work on
     * it: document_outline, read_document and grep_document on a long PDF or Word file,
     * file_read on text.
     */
    private Tool fetch(UserId user, Accounts<ConnectedMailbox> accounts, ToolBinding binding,
                       Optional<ToolCallScope> caller) {
        return new OfficeTool(FETCH,
                "Copy one attachment of a message into your working directory, so the file and document tools "
                        + "can open it: document_outline, read_document and grep_document for a long PDF or Word "
                        + "file, file_read for text. Returns the path to pass them.",
                object(props(
                        "account", MailTools.account(accounts, false),
                        "folder", string("The folder the message was listed in; the inbox when omitted."),
                        "id", string("The message id from " + MailTools.LIST + "."),
                        "attachment_id", string("The attachment id from " + MailTools.READ + "."),
                        "path", string("Where to put it in your working directory; \"" + FETCHED
                                + "/<its name>\" when omitted. An existing file there is replaced.")),
                        "id", "attachment_id"),
                args -> {
                    WorkspaceFiles here = workspace.files(caller, binding).orElseThrow(() -> new Refused(NO_WORKSPACE));
                    MailFile file = file(user, accounts, args);
                    String wanted = Optional.ofNullable(str(args, "path")).orElse(FETCHED + "/" + localName(file.name()));
                    Path path = here.roots().resolve(wanted).orElseThrow(() -> new Refused(
                            here.roots().outsideError(wanted).replaceFirst("^Error: ", "")));
                    try {
                        here.write(path, file.data());
                    } catch (IOException e) {
                        throw new Refused("Could not write \"" + wanted + "\": " + e.getMessage());
                    }
                    return "Fetched \"" + file.name() + "\" (" + bytes(file.size()) + ") to "
                            + here.roots().display(path) + " — pass that path to document_outline, read_document, "
                            + "grep_document or file_read.";
                });
    }

    /**
     * The attachment a call names, refused above {@link #MAX_BYTES} — before it is fetched
     * when the store says its size, after when it does not.
     */
    private MailFile file(UserId user, Accounts<ConnectedMailbox> accounts, Map<String, Object> args) {
        ConnectedMailbox box = accounts.one(args);
        String id = required(args, "id");
        String attachmentId = required(args, "attachment_id");
        try (MailStore store = mail.open(user, box.id())) {
            String folder = MailTools.folder(store.folders(), str(args, "folder"));
            List<MailAttachment> listed = store.attachments(folder, id);
            Optional<MailAttachment> named = listed.stream().filter(a -> a.id().equals(attachmentId)).findFirst();
            if (!listed.isEmpty() && named.isEmpty()) {
                throw new Refused("Message " + id + " has no attachment \"" + attachmentId + "\". Its attachments: "
                        + String.join(", ", listed.stream().map(a -> a.id() + " (" + a.name() + ")").toList()) + ".");
            }
            if (named.isPresent() && named.get().size() > MAX_BYTES) throw tooLarge(named.get().name());
            MailFile file = store.attachment(folder, id, attachmentId);
            if (file.size() > MAX_BYTES) throw tooLarge(file.name());
            return file;
        }
    }

    private static Refused tooLarge(String name) {
        return new Refused("\"" + name + "\" is larger than 100 MB.");
    }

    /** The attachment's words: text as it is, HTML reduced, documents through the readers; empty for none. */
    private Optional<String> text(MailFile file) {
        String type = file.contentType().split(";")[0].strip().toLowerCase(Locale.ROOT);
        Optional<String> text;
        if (type.equals("text/html") || type.equals("application/xhtml+xml")) {
            text = Optional.of(MailBody.stripHtml(new String(file.data(), charset(file.contentType()))));
        } else if (isText(type)) {
            text = Optional.of(new String(file.data(), charset(file.contentType())));
        } else if (reader.canRead(file.contentType())) {
            try {
                text = reader.read(file.name(), file.contentType(), new ByteArrayInputStream(file.data()));
            } catch (IOException e) {
                text = Optional.empty();
            }
        } else {
            text = Optional.empty();
        }
        return text.filter(t -> !t.isBlank());
    }

    /** Plain text in all but name: text/*, JSON, XML. RTF is a document; the readers take it. */
    private static boolean isText(String type) {
        return (type.startsWith("text/") && !type.equals("text/rtf"))
                || type.equals("application/json") || type.endsWith("+json")
                || type.equals("application/xml") || type.endsWith("+xml");
    }

    /** The charset a content type names; UTF-8 when it names none or one this machine does not know. */
    static Charset charset(String contentType) {
        for (String part : contentType.split(";")) {
            String p = part.strip();
            if (p.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                try {
                    return Charset.forName(p.substring("charset=".length()).replace("\"", "").strip());
                } catch (IllegalArgumentException e) {
                    return StandardCharsets.UTF_8;
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    /** The name a fetched attachment gets: its own, safe as a path segment. */
    static String localName(String name) {
        String safe = name.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]", "_").strip();
        return safe.isEmpty() || safe.equals(".") || safe.equals("..") ? "attachment" : safe;
    }
}
