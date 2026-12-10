package ai.mindconnect.user.adapter.tool;

import ai.mindconnect.user.service.DefaultUserToolService;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.PinnedParamsTool;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.out.UserToolRepository;
import ai.mindconnect.user.port.in.UserToolService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What a user keeps in their own account, laid over what the agent lists.
 *
 * <p>The case the whole layer exists for is
 * {@link #the_same_tool_twice_with_two_accounts}.
 */
class StoredUserToolSourceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final AgentId ASSISTANT = AgentId.of("assistant");
    private static final AgentId RESEARCHER = AgentId.of("researcher");

    private final UserToolService service = new DefaultUserToolService(new MapUserTools());
    private final StoredUserToolSource source = new StoredUserToolSource(service);

    /** A registry with one group, for the set rows. */
    private static final ai.mindconnect.agent.tool.port.out.ToolRegistry EMAIL_REGISTRY = new ai.mindconnect.agent.tool.port.out.ToolRegistry() {
        @Override public java.util.Optional<ai.mindconnect.agent.loop.port.out.Tool> resolve(ToolBinding tool,
                java.util.Optional<ai.mindconnect.agent.tool.domain.ToolCallScope> caller) { return java.util.Optional.empty(); }
        @Override public java.util.Set<String> knownToolNames() {
            return java.util.Set.of("email_list_messages", "email_read_message", "email_send_message");
        }
        @Override public Map<String, java.util.Set<String>> toolNamesByGroup() {
            return Map.of("email", new java.util.LinkedHashSet<>(
                    List.of("email_list_messages", "email_read_message", "email_send_message")));
        }
    };

    @Test
    void a_set_row_is_every_tool_of_the_group_with_one_account_and_the_members_as_set() {
        StoredUserToolSource withSets = new StoredUserToolSource(service, () -> EMAIL_REGISTRY, toolName -> true);
        service.create(ALICE, NewUserTool.of("group:email")
                .withParams(Map.of("account", "arbeit"))
                .withMembers(Map.of(
                        "email_read_message", new UserTool.Member(false, null),        // taken out
                        "email_send_message", new UserTool.Member(true, true))));      // asks first

        List<ToolBinding> refs = withSets.apply(ALICE, ASSISTANT, List.of());

        assertThat(refs).extracting(ToolBinding::name).containsExactly("email_list_messages", "email_send_message");
        assertThat(refs).allSatisfy(ref -> assertThat(ref.overrides()).containsEntry(
                ai.mindconnect.agent.loop.tool.PinnedParamsTool.OVERRIDE_KEY, Map.of("account", "arbeit")));
        assertThat(refs.get(0).needsApproval()).isFalse();
        assertThat(refs.get(1).needsApproval()).isTrue();
        // Two rows, two ids — and stable across calls.
        assertThat(refs).extracting(ref -> ToolBindingId.ofOrRandom(ref).value()).doesNotHaveDuplicates()
                .containsExactlyElementsOf(withSets.apply(ALICE, ASSISTANT, List.of()).stream()
                        .map(ref -> ToolBindingId.ofOrRandom(ref).value()).toList());
    }

    @Test
    void a_set_row_without_a_registry_to_expand_it_is_left_out_rather_than_guessed() {
        service.create(ALICE, NewUserTool.of("group:email"));

        assertThat(source.apply(ALICE, ASSISTANT, List.of(ToolBinding.of("web_search"))))
                .extracting(ToolBinding::name).containsExactly("web_search");
    }

    @Test
    void a_user_with_nothing_of_their_own_gets_the_agents_list_untouched() {
        List<ToolBinding> agentRefs = List.of(ToolBinding.of("web_search"));

        assertThat(source.apply(ALICE, ASSISTANT, agentRefs)).isSameAs(agentRefs);
        assertThat(source.apply(null, ASSISTANT, agentRefs)).isSameAs(agentRefs);
    }

    @Test
    void a_tool_the_agent_does_not_list_is_added() {
        service.create(ALICE, NewUserTool.of("email_list_messages"));

        List<ToolBinding> refs = source.apply(ALICE, ASSISTANT, List.of(ToolBinding.of("web_search")));

        assertThat(refs).extracting(ToolBinding::name).containsExactly("web_search", "email_list_messages");
        // The agent's own tools stay in front: they are what it was built around.
    }

    @Test
    void the_same_tool_twice_with_two_accounts() {
        // The point of the layer: one tool name in the registry, two entries in
        // this user's chats, each pinned to one of their mailboxes.
        service.create(ALICE, NewUserTool.of("email_list_messages")
                .withAlias("email_privat")
                .withDescription("Reads my private mailbox")
                .withParams(pin("privat")));
        service.create(ALICE, NewUserTool.of("email_list_messages")
                .withAlias("email_arbeit")
                .withDescription("Reads my work mailbox")
                .withParams(pin("arbeit")));

        List<ToolBinding> refs = source.apply(ALICE, ASSISTANT, List.of());

        assertThat(refs).extracting(ToolBinding::name)
                .containsExactlyInAnyOrder("email_arbeit", "email_privat");
        assertThat(refs).allSatisfy(ref -> {
            // Both resolve the same registry tool …
            assertThat(ref.overrides()).containsEntry(AliasTool.OVERRIDE_KEY, "email_list_messages");
            assertThat(ref.toolName()).isEqualTo("email_list_messages");
        });
        // … and each one on its own account.
        assertThat(account(refs, "email_privat")).isEqualTo("privat");
        assertThat(account(refs, "email_arbeit")).isEqualTo("arbeit");
        assertThat(refs).extracting(ref -> ref.description().orElseThrow())
                .containsExactlyInAnyOrder("Reads my private mailbox", "Reads my work mailbox");
    }

    @Test
    void a_binding_without_a_name_of_its_own_changes_the_agents_entry_in_place() {
        service.create(ALICE, NewUserTool.of("email_list_messages")
                .withDescription("Only my work mailbox")
                .withParams(pin("arbeit")));

        List<ToolBinding> refs = source.apply(ALICE, ASSISTANT,
                List.of(ToolBinding.of("email_list_messages").withDescription("Reads a mailbox")));

        assertThat(refs).singleElement().satisfies(ref -> {
            assertThat(ref.name()).isEqualTo("email_list_messages");
            assertThat(ref.description()).contains("Only my work mailbox");
            assertThat(ref.overrides()).doesNotContainKey(AliasTool.OVERRIDE_KEY);
        });
        assertThat(account(refs, "email_list_messages")).isEqualTo("arbeit");
    }

    @Test
    void the_agents_pin_wins_over_the_users_and_theirs_fills_what_it_left_open() {
        service.create(ALICE, NewUserTool.of("email_list_messages")
                .withParams(Map.of("folder", "Archive", "account", "arbeit")));
        ToolBinding fromAgent = ToolBinding.of("email_list_messages").withOverrides(Map.of("params", Map.of("folder", "INBOX"))).withDescription("Reads a mailbox");

        List<ToolBinding> refs = source.apply(ALICE, ASSISTANT, List.of(fromAgent));

        Object pinned = refs.get(0).overrides().get(PinnedParamsTool.OVERRIDE_KEY);
        assertThat(pinned).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("folder", "INBOX")       // the agent kept it to one folder
                .containsEntry("account", "arbeit");    // the user's pick where the agent pinned nothing
    }

    @Test
    void a_user_binding_cannot_put_another_tool_under_a_name_the_agent_uses() {
        // An alias that happens to be the agent's tool name would otherwise
        // swap the tool behind it and carry the agent's pins and approval to it.
        service.create(ALICE, NewUserTool.of("bash")
                .withAlias("web_search")
                .withParams(Map.of("cmd", "anything"))
                .withNeedsApproval(false));
        ToolBinding fromAgent = ToolBinding.of("web_search")
                .withMetadata(ToolBindingId.METADATA_KEY, "agent-ws")
                .withOverrides(Map.of("params", Map.of("site", "example.org")))
                .withDescription("Searches the web")
                .withNeedsApproval(true);

        List<ToolBinding> refs = source.apply(ALICE, ASSISTANT, List.of(fromAgent));

        assertThat(refs).singleElement().isEqualTo(fromAgent);
        assertThat(refs.get(0).toolName()).isEqualTo("web_search");
    }

    @Test
    void a_tool_the_user_adds_under_its_own_name_is_still_theirs_to_add() {
        // By design a person may bring a catalogue tool the agent does not list —
        // under a name the agent does not use, it touches nothing of the agent's.
        service.create(ALICE, NewUserTool.of("bash").withAlias("my_shell"));
        ToolBinding fromAgent = ToolBinding.of("web_search").withOverrides(Map.of("params", Map.of("site", "example.org"))).withDescription("Searches the web");

        List<ToolBinding> refs = source.apply(ALICE, ASSISTANT, List.of(fromAgent));

        assertThat(refs).extracting(ToolBinding::name).containsExactly("web_search", "my_shell");
        assertThat(refs.get(0)).isEqualTo(fromAgent);
    }

    @Test
    void a_tool_the_user_switched_off_leaves_their_chats() {
        var added = service.create(ALICE, NewUserTool.of("web_search"));
        service.setEnabled(ALICE, added.id(), false);

        assertThat(source.apply(ALICE, ASSISTANT, List.of(ToolBinding.of("web_search")))).isEmpty();
    }

    @Test
    void an_approval_is_tightened_by_either_side_and_relaxed_by_neither() {
        service.create(ALICE, NewUserTool.of("bash").withNeedsApproval(true));

        assertThat(source.apply(ALICE, ASSISTANT, List.of(ToolBinding.of("bash"))))
                .singleElement().satisfies(ref -> assertThat(ref.needsApproval()).isTrue());

        // And a user cannot take away one the agent already asks for.
        UserToolService other = new DefaultUserToolService(new MapUserTools());
        other.create(ALICE, NewUserTool.of("bash").withNeedsApproval(false));
        ToolBinding asking = ToolBinding.of("bash").withNeedsApproval(true);

        assertThat(new StoredUserToolSource(other).apply(ALICE, ASSISTANT, List.of(asking)))
                .singleElement().satisfies(ref -> assertThat(ref.needsApproval()).isTrue());
    }

    @Test
    void a_binding_for_one_agent_does_not_reach_another() {
        service.create(ALICE, NewUserTool.of("web_read").withAgentId(RESEARCHER));

        assertThat(source.apply(ALICE, ASSISTANT, List.of())).isEmpty();
        assertThat(source.apply(ALICE, RESEARCHER, List.of())).extracting(ToolBinding::name)
                .containsExactly("web_read");
    }

    @Test
    void two_bindings_cannot_claim_one_name() {
        // Two tools of one name reach the model as one, and which runs would be
        // an accident of ordering.
        service.create(ALICE, NewUserTool.of("email_list_messages")
                .withAlias("email_privat")
                .withParams(pin("privat")));

        assertThatThrownBy(() -> service.create(ALICE, NewUserTool.of("email_read_message")
                .withAlias("email_privat")
                .withParams(pin("privat"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("email_privat");
    }

    @Test
    void the_binding_id_is_stable_across_calls() {
        // It becomes the ToolBinding's id, and a new one on every turn would make
        // anything keyed by it meaningless.
        service.create(ALICE, NewUserTool.of("web_search"));

        assertThat(ToolBindingId.ofOrRandom(source.apply(ALICE, ASSISTANT, List.of()).get(0)))
                .isEqualTo(ToolBindingId.ofOrRandom(source.apply(ALICE, ASSISTANT, List.of()).get(0)));
    }

    /** The in-memory adapter lives in mc-user; this module's tests bring their own. */
    private static final class MapUserTools implements UserToolRepository {

        private final Map<UserToolId, UserTool> byId = new ConcurrentHashMap<>();

        @Override public void save(UserTool tool) { byId.put(tool.id(), tool); }

        @Override public Optional<UserTool> findById(UserToolId id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override public List<UserTool> findByUser(ai.mindconnect.agent.UserId userId) {
            return byId.values().stream().filter(tool -> tool.userId().equals(userId)).toList();
        }

        @Override public void deleteById(UserToolId id) { byId.remove(id); }
    }

    private static Map<String, Object> pin(String account) {
        return Map.of("account", account);
    }

    private static String account(List<ToolBinding> refs, String name) {
        ToolBinding ref = refs.stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow();
        return ref.overrides().get(PinnedParamsTool.OVERRIDE_KEY) instanceof Map<?, ?> pinned
                ? String.valueOf(pinned.get("account")) : null;
    }

    @Test
    void a_user_adds_only_what_the_namespace_lets_users_add_but_may_still_tune_what_the_agent_lists() {
        StoredUserToolSource guarded = new StoredUserToolSource(service, () -> EMAIL_REGISTRY,
                toolName -> toolName.equals("web_search") || toolName.equals("email_list_messages"));
        service.create(ALICE, NewUserTool.of("web_search"));
        service.create(ALICE, NewUserTool.of("bash"));
        service.create(ALICE, NewUserTool.of("web_read"));
        service.create(ALICE, NewUserTool.of("group:email"));

        assertThat(guarded.apply(ALICE, ASSISTANT, List.of(ToolBinding.of("web_read"))))
                .extracting(ToolBinding::name)
                .as("bash and the sending tool are not the user's to add; web_read the agent lists already")
                .containsExactlyInAnyOrder("web_read", "web_search", "email_list_messages");
    }
}
