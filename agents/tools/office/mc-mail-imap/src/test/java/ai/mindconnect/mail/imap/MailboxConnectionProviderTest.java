package ai.mindconnect.mail.imap;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Optional;

/** The module declares the mailbox card and brings no tools of its own any more — mail_… does the work. */
class MailboxConnectionProviderTest {

    @Test
    void declares_the_mailbox_card_and_no_tools() {
        MailboxConnectionProvider provider = new MailboxConnectionProvider();

        assertThat(provider.toolNames()).isEmpty();
        assertThat(provider.connectionSpec()).isPresent();
        assertThat(provider.connectionSpec().orElseThrow().provider()).isEqualTo(MailAccount.PROVIDER);
        assertThat(provider.connectionTester()).isPresent();
        assertThat(provider.create(new ToolRequest(ToolBinding.of("email_list_messages"), Optional.empty()))).isEmpty();
    }
}
