package ai.mindconnect.mail.imap;

import java.time.Instant;

/**
 * Which messages of a folder a {@link Mailbox#list listing} takes; every value
 * is optional, and one left out does not narrow.
 *
 * <pre>{@code
 * mailbox.list(MailFilter.of().unseenOnly(true).from("carol@example.com").build(), 25, 0);
 * }</pre>
 *
 * @param unseenOnly only messages not marked as read; POP3 knows no such mark and ignores it
 * @param from       only messages whose sender contains this, or null
 * @param subject    only messages whose subject contains this, or null
 * @param since      only messages received at or after this, or null
 * @param before     only messages received before this, or null
 */
public record MailFilter(boolean unseenOnly, String from, String subject, Instant since, Instant before) {

    /** Starts a filter that lets every message through until it is narrowed. */
    public static Builder of() {
        return new Builder();
    }

    /** Collects the optional values of a {@link MailFilter}. */
    public static final class Builder {

        private boolean unseenOnly;
        private String from;
        private String subject;
        private Instant since;
        private Instant before;

        private Builder() {
        }

        public Builder unseenOnly(boolean unseenOnly) {
            this.unseenOnly = unseenOnly;
            return this;
        }

        public Builder from(String from) {
            this.from = from;
            return this;
        }

        public Builder subject(String subject) {
            this.subject = subject;
            return this;
        }

        public Builder since(Instant since) {
            this.since = since;
            return this;
        }

        public Builder before(Instant before) {
            this.before = before;
            return this;
        }

        public MailFilter build() {
            return new MailFilter(unseenOnly, from, subject, since, before);
        }
    }
}
