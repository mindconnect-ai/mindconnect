package ai.mindconnect.mail.imap;

import java.util.List;

/**
 * One message as {@link MailSender#send} sends it; only the recipients are
 * required.
 *
 * <pre>{@code
 * MailSender.send(account, OutgoingMail.of(List.of("bob@example.com"))
 *         .subject("Invoice").body("<p>Attached.</p>").html(true).attachments(files).build());
 * }</pre>
 *
 * @param to          who it goes to; at least one, checked when it is sent
 * @param cc          who gets a copy
 * @param subject     the subject line, or null for none
 * @param body        the text, or null for none
 * @param html        true when the body is HTML, false for plain text
 * @param attachments the files that go with it
 */
public record OutgoingMail(List<String> to, List<String> cc, String subject, String body, boolean html,
                           List<Attachment> attachments) {

    public OutgoingMail {
        to = to == null ? List.of() : List.copyOf(to);
        cc = cc == null ? List.of() : List.copyOf(cc);
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }

    /** A file that goes with a message. */
    public record Attachment(String name, String contentType, byte[] data) { }

    /** Starts a message to {@code to}; everything else is optional. */
    public static Builder of(List<String> to) {
        return new Builder(to);
    }

    /** Collects the optional values of an {@link OutgoingMail}. */
    public static final class Builder {

        private final List<String> to;
        private List<String> cc = List.of();
        private String subject;
        private String body;
        private boolean html;
        private List<Attachment> attachments = List.of();

        private Builder(List<String> to) {
            this.to = to;
        }

        public Builder cc(List<String> cc) {
            this.cc = cc;
            return this;
        }

        public Builder subject(String subject) {
            this.subject = subject;
            return this;
        }

        public Builder body(String body) {
            this.body = body;
            return this;
        }

        public Builder html(boolean html) {
            this.html = html;
            return this;
        }

        public Builder attachments(List<Attachment> attachments) {
            this.attachments = attachments;
            return this;
        }

        public OutgoingMail build() {
            return new OutgoingMail(to, cc, subject, body, html, attachments);
        }
    }
}
