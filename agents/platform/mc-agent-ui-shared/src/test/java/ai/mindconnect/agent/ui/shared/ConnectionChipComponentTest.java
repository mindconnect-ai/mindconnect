package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource.Account;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource.State;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Whether the accounts behind the tools still work: the chips in the tool
 * picker's group headings, the check that replaces them, and the badge over
 * the composer.
 */
class ConnectionChipComponentTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final String HREF = "/admin/profile?section=connections";

    /** Mail on any mailbox, ssh on its own server, web on nothing at all. */
    private final ToolRegistry tools = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(ToolRequest request) {
            return Optional.empty();
        }

        @Override
        public Map<String, Set<String>> toolNamesByGroup() {
            return Map.of("office", Set.of("mail_list"), "ssh", Set.of("ssh_run"), "web", Set.of("web_search"));
        }

        @Override
        public List<ConnectionSpec> connectionSpecs() {
            return List.of(spec("email", "E-mail"), spec("microsoft", "Microsoft account"), spec("ssh", "SSH server"));
        }

        @Override
        public Set<String> connectionProviders(String toolName) {
            return switch (toolName) {
                case "mail_list" -> Set.of("email", "microsoft");
                case "ssh_run" -> Set.of("ssh");
                default -> Set.of();
            };
        }
    };

    private final List<Account> accounts = new ArrayList<>();
    private final List<Set<String>> checks = new ArrayList<>();

    private final ChatConnectionSource connections = new ChatConnectionSource() {
        @Override
        public List<Account> of(UserId user, Set<String> providers) {
            return accounts.stream().filter(a -> providers.contains(a.provider())).toList();
        }

        @Override
        public List<Account> checked(UserId user, Set<String> providers) {
            checks.add(providers);
            return of(user, providers);
        }

        @Override
        public String connectHref() {
            return HREF;
        }
    };

    private final ConnectionChipComponent chips = new ConnectionChipComponent(tools, connections);

    private static ConnectionSpec spec(String provider, String title) {
        return new ConnectionSpec(provider, title, null, null, List.of(), null, false);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().writeValueAsString(node);
    }

    @Test
    void aUsableAccountShowsItsTitleAndName_aGroupWithoutAccountsShowsNoChip() throws Exception {
        accounts.add(new Account("microsoft", "alice@example.com", State.CONNECTED, null));

        var shown = chips.forPicker(ALICE, tools.toolNamesByGroup()).chipsByGroup();

        assertThat(shown).containsOnlyKeys("office", "ssh");
        assertThat(json(shown.get("office")))
                .contains("\"id\":\"" + ConnectionChipComponent.chipsId("office") + "\"")
                .contains("✓ Microsoft account · alice@example.com", "chat-conn-chip--ok")
                .doesNotContain("Reconnect");
    }

    @Test
    void anExpiredAccountWarnsAndLinksToTheProfile() throws Exception {
        accounts.add(new Account("microsoft", "alice@example.com", State.EXPIRED, "token revoked"));
        accounts.add(new Account("ssh", "Box", State.ERROR, "Permission denied"));

        var shown = chips.forPicker(ALICE, tools.toolNamesByGroup()).chipsByGroup();

        assertThat(json(shown.get("office")))
                .contains("⚠ Microsoft account: expired ·", "chat-conn-chip--warn", "\"label\":\"Reconnect\"")
                .contains("\"href\":\"" + HREF + "\"");
        assertThat(json(shown.get("ssh"))).contains("⚠ SSH server: error ·");
    }

    @Test
    void noAccountAtAllOffersToConnectOne() throws Exception {
        var shown = chips.forPicker(ALICE, tools.toolNamesByGroup()).chipsByGroup();

        assertThat(json(shown.get("ssh")))
                .contains("Not connected ·", "\"label\":\"Connect\"", "chat-conn-chip--missing");
    }

    @Test
    void theCheckTriesTheAccountsOfTheNamedGroupsAndReplacesTheirChips() throws Exception {
        accounts.add(new Account("ssh", "Box", State.CONNECTED, null));

        String patch = json(chips.checked(ALICE, List.of("ssh", "web")));

        assertThat(checks).containsExactly(Set.of("ssh"));
        assertThat(patch).contains("\"op\":\"REPLACE\"", "\"targetId\":\"" + ConnectionChipComponent.chipsId("ssh") + "\"")
                .contains("✓ SSH server · Box")
                .doesNotContain(ConnectionChipComponent.chipsId("web"));
        assertThat(chips.recheckTrigger(List.of("office", "ssh")).getUrl())
                .isEqualTo(ConnectionChipComponent.CHECK_URL + "?group=office&group=ssh");
    }

    @Test
    void thePickerOpensWithTheStoredChipsAndAsksForTheCheck() throws Exception {
        accounts.add(new Account("ssh", "Box", State.EXPIRED, null));
        var shown = chips.forPicker(ALICE, tools.toolNamesByGroup());

        String picker = json(ToolPickerComponent.node(tools.toolNamesByGroup(), Map.of(), Map.of(),
                (tool, state) -> null, (group, state) -> null, shown));

        assertThat(picker).contains("⚠ SSH server: expired ·", "chat-autoload", ConnectionChipComponent.CHECK_URL);
        assertThat(checks).isEmpty();
    }

    @Test
    void theBadgeNamesWhatIsNotUsable_andIsAbsentWhenAllIsWell() throws Exception {
        accounts.add(new Account("microsoft", "alice@example.com", State.EXPIRED, null));

        assertThat(json(chips.badge(ALICE, List.of("mail_list", "web_search")).orElseThrow()))
                .contains("\"id\":\"" + ConnectionChipComponent.BADGE_ID + "\"")
                .contains("⚠ Microsoft account expired ·", "\"label\":\"Reconnect\"", "\"href\":\"" + HREF + "\"");

        accounts.clear();
        accounts.add(new Account("microsoft", "alice@example.com", State.CONNECTED, null));
        assertThat(chips.badge(ALICE, List.of("mail_list"))).isEmpty();
        assertThat(json(chips.badge(ALICE, List.of("ssh_run")).orElseThrow()))
                .contains("⚠ SSH server not connected ·", "\"label\":\"Connect\"");
        assertThat(chips.badge(ALICE, List.of("web_search"))).isEmpty();
    }

    @Test
    void aHostThatKeepsNoAccountsShowsNothing() {
        var none = new ConnectionChipComponent(tools, ChatConnectionSource.NONE);

        assertThat(none.forPicker(ALICE, tools.toolNamesByGroup()).chipsByGroup()).isEmpty();
        assertThat(none.badge(ALICE, List.of("ssh_run"))).isEmpty();
    }
}
