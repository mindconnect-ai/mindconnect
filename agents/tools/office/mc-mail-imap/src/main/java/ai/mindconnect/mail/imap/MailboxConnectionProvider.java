package ai.mindconnect.mail.imap;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.MultiToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;
import java.util.Set;

/**
 * Declares the IMAP connection card ({@link MailAccount}) and its Test button;
 * the {@code mail_*} tools live in mc-agent-tools-mail. A provider with no tool
 * names still declares its connection, which puts the card on every profile.
 */
public class MailboxConnectionProvider implements MultiToolProvider {

    /** The group the card is filed under. */
    static final String GROUP = "email";

    @Override public String group() { return GROUP; }

    @Override public Set<String> toolNames() { return Set.of(); }

    @Override public Optional<ConnectionSpec> connectionSpec() { return Optional.of(MailAccount.connectionSpec()); }

    /** Signs in to the mailbox and, when it can send, to SMTP. */
    @Override
    public Optional<ConnectionTester> connectionTester() {
        return Optional.of(connection -> {
            try {
                return Mailbox.probe(MailAccount.from(connection));
            } catch (MailConfigurationException e) {
                return ConnectionTest.failed(e.getMessage());
            }
        });
    }

    @Override
    public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller) {
        return Optional.empty();
    }
}
