package ai.mindconnect.office.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.mail.MailAccounts;

/** The mail tools that change a mailbox or send from it ask before they run; the ones that read do not. */
class MailToolApprovalTest {

    private static final UserId ALICE = UserId.of("alice");

    @Test
    void the_tools_that_change_a_mailbox_need_approval_and_the_ones_that_read_do_not() {
        MailToolProvider provider = new MailToolProvider();
        provider.bind(MapToolEnvironment.builder().service(MailAccounts.class, new MemoryMail().box("work").accounts())
                .build());

        for (String name : List.of("mail_mark_read", "mail_move", "mail_delete", "mail_send")) {
            assertThat(provider.create(name, null, Optional.of(ToolCallScope.detached(ALICE))).orElseThrow()
                    .needsApproval()).as(name).isTrue();
        }
        for (String name : List.of("mail_folders", "mail_list", "mail_read")) {
            assertThat(provider.create(name, null, Optional.of(ToolCallScope.detached(ALICE))).orElseThrow()
                    .needsApproval()).as(name).isFalse();
        }
    }
}
