package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.mail.MailAccounts;

/** The mail tools that change a mailbox, send from it or write a file ask before they run; the ones that read do not. */
class MailToolApprovalTest {

    private static final UserId ALICE = UserId.of("alice");

    @Test
    void the_tools_that_change_a_mailbox_need_approval_and_the_ones_that_read_do_not() {
        MailToolProvider provider = new MailToolProvider();
        provider.bind(MapToolEnvironment.builder().service(MailAccounts.class, new MemoryMail().box("work").accounts())
                .build());

        for (String name : List.of("mail_mark_read", "mail_move", "mail_delete", "mail_send", "mail_draft",
                // It writes into the working directory and replaces a file of the same name.
                "mail_attachment_fetch")) {
            assertThat(provider.create(new ToolRequest(ToolBinding.of(name), Optional.of(ToolCallScope.detached(ALICE)))).orElseThrow()
                    .needsApproval()).as(name).isTrue();
        }
        for (String name : List.of("mail_folders", "mail_list", "mail_read", "mail_attachment_read")) {
            assertThat(provider.create(new ToolRequest(ToolBinding.of(name), Optional.of(ToolCallScope.detached(ALICE)))).orElseThrow()
                    .needsApproval()).as(name).isFalse();
        }
    }

    @Test
    void a_catalog_asking_for_nobody_in_particular_sees_each_tool_without_a_user_but_cannot_run_it() {
        MailToolProvider provider = new MailToolProvider();
        provider.bind(MapToolEnvironment.builder().service(MailAccounts.class, new MemoryMail().box("work").accounts())
                .build());

        for (String name : provider.toolNames()) {
            Tool tool = provider.create(new ToolRequest(ToolBinding.of(name), Optional.empty())).orElseThrow();
            assertThat(tool.definition().name()).isEqualTo(name);
            assertThat(tool.definition().description()).isNotBlank();
            assertThat(tool.execute(ToolCall.of("c1", name, Map.of()))).isInstanceOfSatisfying(ToolOutput.Completed.class,
                    done -> assertThat(done.failed()).isTrue());
        }
        assertThat(provider.create(new ToolRequest(ToolBinding.of("mail_send"), Optional.empty())).orElseThrow().needsApproval()).isTrue();
        assertThat(provider.create(new ToolRequest(ToolBinding.of("mail_list"), Optional.of(ToolCallScope.NONE)))).as("a call without a user")
                .isEmpty();
    }
}
