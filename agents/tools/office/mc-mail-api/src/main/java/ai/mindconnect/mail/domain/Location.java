package ai.mindconnect.mail.domain;

import java.util.Objects;

/**
 * Where a message lies: which account, which folder.
 *
 * <p>Carried on the message so nothing above the port recovers it from a string.
 *
 * @param account  the mailbox id, {@code provider.key} — {@code email.freemail},
 *                 {@code microsoft.work} — as {@link ConnectedMailbox#id()} spells it
 * @param folderId the folder, as {@link ai.mindconnect.mail.port.out.MailStore#folders()} named it
 */
public record Location(String account, String folderId) {

    public Location {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(folderId, "folderId");
    }

    public Location inFolder(String otherFolderId) {
        return new Location(account, otherFolderId);
    }
}
