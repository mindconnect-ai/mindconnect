package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.mail.MailAccounts;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** With a host that shows mails, every message a tool names comes with the link that opens it there. */
class MailLinkToolsTest {

    private static final UserId ME = MemoryMail.ME;
    private static final Instant T0 = Instant.parse("2026-09-23T08:00:00Z");
    private static final MailLink LINK = (mailbox, folder, id) -> "/mail?account=" + mailbox + "&folder=" + folder
            + "&message=" + id;

    private final MemoryMail mail = new MemoryMail().box("privat");
    private final MailAccounts accounts = mail.accounts();

    @Test
    void every_listed_and_read_message_carries_its_link_and_the_list_says_how_to_use_it() {
        String id = mail.deliver("privat", "INBOX", "Invoice 4711", "bob@example.com", T0);
        MailTools tools = new MailTools(accounts, UserTimeZone.fixed(ZoneOffset.UTC), null, LINK);
        String link = "  link: /mail?account=memory.privat&folder=INBOX&message=" + id + "\n";

        assertThat(answer(tools, MailTools.LIST, Map.of("account", "memory.privat"))).contains(link);
        assertThat(answer(tools, MailTools.READ, Map.of("account", "memory.privat", "id", id))).contains(link);
        assertThat(tools.create(MailTools.LIST, ME).orElseThrow().definition().description())
                .endsWith(OfficeTool.LINKED);
    }

    @Test
    void without_a_host_that_shows_mails_there_is_no_link() {
        mail.deliver("privat", "INBOX", "Invoice 4711", "bob@example.com", T0);
        MailTools tools = new MailTools(accounts, UserTimeZone.fixed(ZoneOffset.UTC), null, null);

        assertThat(answer(tools, MailTools.LIST, Map.of("account", "memory.privat"))).doesNotContain("link:");
        assertThat(tools.create(MailTools.LIST, ME).orElseThrow().definition().description())
                .doesNotContain("Markdown");
    }

    @Test
    void the_provider_finds_the_link_in_the_tool_environment() {
        MailToolProvider with = new MailToolProvider();
        with.bind(MapToolEnvironment.builder().service(MailAccounts.class, accounts).service(MailLink.class, LINK).build());
        MailToolProvider without = new MailToolProvider();
        without.bind(MapToolEnvironment.builder().service(MailAccounts.class, accounts).build());

        assertThat(description(with)).endsWith(OfficeTool.LINKED);
        assertThat(description(without)).doesNotContain("Markdown");
    }

    private static String description(MailToolProvider provider) {
        return provider.create(new ToolRequest(ToolBinding.of(MailTools.LIST), Optional.empty())).orElseThrow().definition().description();
    }

    private static String answer(MailTools tools, String name, Map<String, Object> arguments) {
        Tool tool = tools.create(name, ME).orElseThrow();
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("call", name, arguments))).text();
    }
}
