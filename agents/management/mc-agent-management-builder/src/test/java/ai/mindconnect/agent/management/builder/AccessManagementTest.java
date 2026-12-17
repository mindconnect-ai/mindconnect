package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessAuditListener;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.plugin.Plugin;

/**
 * A namespace's groups and grants, kept through {@code accessManagement()}: its managers' to change, told
 * to the listeners, and what the grants say holds for the agents a user sees and runs.
 */
@Timeout(30)
class AccessManagementTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BOB = UserId.of("bob");
    private static final UserId DAVE = UserId.of("dave");
    private static final List<String> BANK = List.of("bank_x", "bank_y", "writer");

    @TempDir
    Path data;

    private final List<AccessChange> changes = new ArrayList<>();

    private LocalManagementRuntime runtime() {
        return runtime(Plugin.of("no-rule", registry -> { }));
    }

    private LocalManagementRuntime runtime(Plugin rule) {
        LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .modelGateway(new ScriptedModel().alwaysAnswer("Answered.")).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("audit", registry -> registry.contribute(AccessAuditListener.class,
                        new AccessAuditListener() {
                            @Override
                            public void onDecided(AccessDecision decision) {
                            }

                            @Override
                            public void onChanged(AccessChange change) {
                                changes.add(change);
                            }
                        })))
                .plugin(rule)
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        for (UserId user : List.of(ANNA, BOB, DAVE)) {
            runtime.namespaceService().invite(ACME, CAROL, runtime.namespaceService().actor(user).email(),
                    NamespaceRole.USER);
        }
        return runtime;
    }

    @Test
    void a_manager_keeps_the_groups_and_grants_and_every_change_is_told() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement carols = runtime.in(Scope.of(ACME, CAROL)).accessManagement();
            var anna = runtime.namespaceService().actor(ANNA).email();

            carols.setGroupMembers("support", Set.of(anna));
            carols.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"), AccessAction.USE);

            assertThat(carols.getGroups()).containsEntry("support", Set.of(anna));
            assertThat(carols.getGrants(AccessResource.Agent.of("helpdesk"))).singleElement()
                    .satisfies(grant -> assertThat(grant.grantees()).containsExactly("group:support"));
            carols.clearGrants(AccessResource.Agent.of("helpdesk"));
            carols.deleteGroup("support");

            assertThat(carols.getGrants(AccessResource.Agent.of("helpdesk"))).isEmpty();
            assertThat(carols.getGroups()).isEmpty();
            assertThat(changes).hasSize(4).allSatisfy(change -> assertThat(change.who().is(CAROL)).isTrue());
        }
    }

    @Test
    void a_manager_invites_promotes_demotes_and_removes_a_member_and_every_change_is_told() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement carols = runtime.in(Scope.of(ACME, CAROL)).accessManagement();
            var carol = runtime.namespaceService().actor(CAROL).email();
            var erin = runtime.namespaceService().address("erin");

            carols.setMember(Email.of("erin"), NamespaceRole.USER);
            carols.setMember(erin, NamespaceRole.USER);
            assertThat(carols.getMembers()).containsEntry(erin, NamespaceRole.USER).containsEntry(carol,
                    NamespaceRole.ADMIN);
            carols.setMember(erin, NamespaceRole.ADMIN);
            assertThat(carols.getMembers()).containsEntry(erin, NamespaceRole.ADMIN);
            carols.setMember(erin, NamespaceRole.USER);
            carols.deleteMember(erin);
            carols.deleteMember(erin);

            assertThat(carols.getMembers()).doesNotContainKey(erin);
            assertThat(changes).extracting(AccessChange::change).containsExactly("member " + erin + " = USER",
                    "member " + erin + " = USER", "member " + erin + " = ADMIN", "member " + erin + " = USER",
                    "member " + erin + " removed", "member " + erin + " removed");
            assertThat(changes).allSatisfy(change -> assertThat(change.who().is(CAROL)).isTrue());
        }
    }

    @Test
    void the_namespace_services_own_rules_hold_the_creator_stays_an_admin() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement carols = runtime.in(Scope.of(ACME, CAROL)).accessManagement();
            var carol = runtime.namespaceService().actor(CAROL).email();

            assertThatThrownBy(() -> carols.setMember(carol, NamespaceRole.USER))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> carols.deleteMember(carol)).isInstanceOf(IllegalArgumentException.class);
            assertThat(carols.getMembers()).containsEntry(carol, NamespaceRole.ADMIN);
        }
    }

    @Test
    void a_member_who_does_not_manage_the_namespace_changes_no_member() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement annas = runtime.in(Scope.of(ACME, ANNA)).accessManagement();
            var bob = runtime.namespaceService().actor(BOB).email();

            assertThatThrownBy(annas::getMembers).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.setMember(bob, NamespaceRole.ADMIN))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.deleteMember(bob)).isInstanceOf(AccessDeniedException.class);
            assertThat(changes).isEmpty();
        }
    }

    @Test
    void anybody_who_does_not_manage_the_namespace_is_refused() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement annas = runtime.in(Scope.of(ACME, ANNA)).accessManagement();

            assertThatThrownBy(annas::getGroups).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.setGroupMembers("mine", Set.of()))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.setGrants(AccessResource.Skill.of("x"), Set.of("group:mine"),
                    AccessAction.USE)).isInstanceOf(AccessDeniedException.class);
            assertThat(changes).isEmpty();
        }
    }

    @Test
    void the_system_keeps_the_groups_and_grants_and_nobody_keeps_none() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement systems = runtime.in(Scope.system(ACME)).accessManagement();
            AccessManagement nobodys = runtime.in(Scope.of(ACME)).accessManagement();

            systems.setGroupMembers("support", Set.of(Email.of("anna@acme.example")));
            systems.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"), AccessAction.USE);
            assertThat(systems.getGroups()).containsKey("support");
            assertThat(systems.getGrants(AccessResource.Agent.of("helpdesk"))).hasSize(1);

            assertThatThrownBy(nobodys::getGroups).isInstanceOfAny(AccessDeniedException.class,
                    IllegalStateException.class);
            assertThatThrownBy(() -> nobodys.deleteGroup("support")).isInstanceOfAny(AccessDeniedException.class,
                    IllegalStateException.class);
            assertThatThrownBy(() -> nobodys.clearGrants(AccessResource.Agent.of("helpdesk")))
                    .isInstanceOfAny(AccessDeniedException.class, IllegalStateException.class);
            assertThat(systems.getGroups()).containsKey("support");
            assertThat(systems.getGrants(AccessResource.Agent.of("helpdesk"))).hasSize(1);
        }
    }

    @Test
    void a_restricted_agent_is_listed_and_run_only_for_those_it_is_granted_to() {
        try (LocalManagementRuntime runtime = runtime()) {
            var carol = runtime.in(Scope.of(ACME, CAROL));
            carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("helpdesk", "any")
                    .withDescription("Helps.").withInstructions("You help.")));
            carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("writer", "any")
                    .withDescription("Writes.").withInstructions("You write.")));
            carol.accessManagement().setGroupMembers("support", Set.of(runtime.namespaceService().actor(ANNA).email()));
            carol.accessManagement().setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"),
                    AccessAction.USE);

            var bob = runtime.in(Scope.of(ACME, BOB));
            assertThat(bob.agentManagement().getAgents()).extracting(agent -> agent.definition().name())
                    .containsExactly("writer");
            assertThat(bob.agentManagement().findAgentByName("helpdesk")).isEmpty();
            assertThatThrownBy(() -> bob.openSession(StoredAgents.named(bob, "helpdesk"))).isInstanceOf(NotFoundException.class);
            assertThat(runtime.in(Scope.of(ACME, ANNA)).agentManagement().getAgents())
                    .extracting(agent -> agent.definition().name()).containsExactlyInAnyOrder("helpdesk", "writer");
        }
    }

    @Test
    void with_overlapping_grants_each_ones_list_check_and_open_by_name_agree() {
        try (LocalManagementRuntime runtime = runtime()) {
            bank(runtime);

            // bank_* is Anna's, bank_x Bob's as well: a grant that names somebody lets them, one of those is enough.
            seesExactly(runtime, ANNA, "bank_x", "bank_y", "writer");
            seesExactly(runtime, BOB, "bank_x", "writer");
            seesExactly(runtime, DAVE, "writer");
            seesExactly(runtime, CAROL, "bank_x", "bank_y", "writer");
        }
    }

    @Test
    void a_plugin_rule_that_lets_a_third_user_at_a_granted_agent_shows_it_in_their_list() {
        Plugin daveUsesBankX = Plugin.of("dave-uses-bank-x", registry -> registry.contribute(AccessRule.class,
                AccessRule.on(AccessResource.Agent.class, (who, action, agent) -> who.is(DAVE)
                        && agent.name().equals("bank_x") ? AccessVote.ALLOW : AccessVote.ABSTAIN)));
        try (LocalManagementRuntime runtime = runtime(daveUsesBankX)) {
            bank(runtime);

            seesExactly(runtime, DAVE, "bank_x", "writer");
            seesExactly(runtime, BOB, "bank_x", "writer");
        }
    }

    @Test
    void renaming_or_deleting_an_agent_takes_the_grants_on_its_name_along() {
        try (LocalManagementRuntime runtime = runtime()) {
            bank(runtime);
            var carol = runtime.in(Scope.of(ACME, CAROL));
            ManagedAgent bankX = carol.agentManagement().findAgentByName("bank_x").orElseThrow();

            carol.agentManagement().update(bankX.id(), bankX.version(),
                    stored -> stored.withDefinition(stored.definition().withName("vault")));

            assertThat(carol.accessManagement().getGrants(AccessResource.Agent.of("vault"))).singleElement()
                    .satisfies(grant -> assertThat(grant.name()).isEqualTo("vault"));
            assertThat(carol.accessManagement().getGrants(AccessResource.Agent.of("bank_x")))
                    .as("the pattern stays").singleElement()
                    .satisfies(grant -> assertThat(grant.name()).isEqualTo("bank_*"));
            seesExactly(runtime, BOB, "vault", "writer");

            carol.agentManagement().delete(bankX.id());
            assertThat(carol.accessManagement().getGrants(AccessResource.Agent.of("vault"))).isEmpty();
            assertThat(carol.accessManagement().getGrants(AccessResource.Agent.of("bank_y"))).hasSize(1);
        }
    }

    @Test
    void a_restricted_model_is_refused_as_a_users_choice_while_an_agent_stored_on_it_still_runs() {
        try (LocalManagementRuntime runtime = runtime()) {
            var carol = runtime.in(Scope.of(ACME, CAROL));
            carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("deep", "premium")
                    .withDescription("Thinks.").withInstructions("You think.")));
            AgentDefinition writer = carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of("writer", "any")
                    .withDescription("Writes.").withInstructions("You write."))).definition();
            carol.accessManagement().setGrants(AccessResource.LlmConfig.of("premium"),
                    Set.of(AccessGrant.user(runtime.namespaceService().actor(ANNA).email())), AccessAction.USE);

            var bob = runtime.in(Scope.of(ACME, BOB));
            try (ManagedSessionHandle deep = bob.openSession(StoredAgents.named(bob, "deep"))) {
                assertThat(deep.ask("Hello?")).as("the agent on its own model, a turn and all").isEqualTo("Answered.");
            }
            try (ManagedSessionHandle writing = bob.openSession(StoredAgents.named(bob, "writer"))) {
                assertThatThrownBy(() -> bob.sessionManagement().changeAgent(writing.sessionId(),
                        writer.withModel("premium"))).isInstanceOf(AccessDeniedException.class);
            }
            var anna = runtime.in(Scope.of(ACME, ANNA));
            try (ManagedSessionHandle writing = anna.openSession(StoredAgents.named(anna, "writer"))) {
                anna.sessionManagement().changeAgent(writing.sessionId(), writer.withModel("premium"));
                assertThat(writing.ask("Hello?")).isEqualTo("Answered.");
            }
        }
    }

    @Test
    void a_grant_gives_use_alone_while_one_stored_with_another_action_stays_readable_and_in_force() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement carols = runtime.in(Scope.of(ACME, CAROL)).accessManagement();
            String anna = AccessGrant.user(runtime.namespaceService().actor(ANNA).email());
            assertThatThrownBy(() -> carols.setGrants(AccessResource.Agent.of("helpdesk"), Set.of(anna),
                    AccessAction.MANAGE)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("USE");

            // As an earlier version stored it.
            runtime.namespaceService().changeAccess(ACME, ns -> ns.withGrant(AccessGrant.on(
                    AccessResource.Agent.of("helpdesk"), Set.of(anna), AccessAction.MANAGE)));

            carols.setGrants(AccessResource.Agent.of("helpdesk"), Set.of(anna), AccessAction.USE);

            assertThat(carols.getGrants(AccessResource.Agent.of("helpdesk"))).extracting(AccessGrant::action)
                    .containsExactlyInAnyOrder(AccessAction.MANAGE, AccessAction.USE);
            var annas = runtime.in(Scope.of(ACME, ANNA)).agentManagement();
            runtime.in(Scope.of(ACME, CAROL)).agentManagement().create(ManagedAgent.of(AgentDefinition.of(
                    "helpdesk", "any").withDescription("Helps.").withInstructions("You help.")));
            ManagedAgent helpdesk = annas.findAgentByName("helpdesk").orElseThrow();
            annas.update(helpdesk.id(), agent -> agent.withDefinition(agent.definition().withDescription("Helps more.")));
            assertThat(annas.findAgentByName("helpdesk").orElseThrow().definition().description())
                    .as("the stored MANAGE grant lets Anna change it").isEqualTo("Helps more.");
        }
    }

    @Test
    void a_bare_name_among_grantees_and_members_is_qualified_as_an_invitation_is_and_a_non_address_refused() {
        try (LocalManagementRuntime runtime = runtime()) {
            AccessManagement carols = runtime.in(Scope.of(ACME, CAROL)).accessManagement();
            var dave = runtime.namespaceService().address("dave");

            carols.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("user:dave"), AccessAction.USE);
            carols.setGroupMembers("support", Set.of(Email.of("dave")));

            assertThat(carols.getGrants(AccessResource.Agent.of("helpdesk"))).singleElement()
                    .satisfies(grant -> assertThat(grant.grantees()).containsExactly(AccessGrant.user(dave)));
            assertThat(carols.getGroups()).containsEntry("support", Set.of(dave));
            assertThatThrownBy(() -> carols.setGrants(AccessResource.Agent.of("helpdesk"),
                    Set.of("user:not an address"), AccessAction.USE)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> carols.setGroupMembers("support",
                    Set.of(Email.of("not an address"))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void the_open_default_namespace_takes_no_grant_as_everyone_manages_it() {
        try (LocalManagementRuntime runtime = runtime()) {
            Namespace open = runtime.namespaceService().defaultNamespace();
            assertThat(runtime.namespaceService().defaultIsOpen()).isTrue();
            AccessManagement annas = runtime.in(Scope.of(open, ANNA)).accessManagement();

            assertThatThrownBy(() -> annas.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"),
                    AccessAction.USE)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("open");
            annas.clearGrants(AccessResource.Agent.of("helpdesk"));
        }
    }

    /** bank_x, bank_y and writer; bank_* granted to Anna, bank_x to Bob. */
    private static void bank(LocalManagementRuntime runtime) {
        var carol = runtime.in(Scope.of(ACME, CAROL));
        for (String name : BANK) {
            carol.agentManagement().create(ManagedAgent.of(AgentDefinition.of(name, "any")
                    .withDescription("Does " + name + ".").withInstructions("You do " + name + ".")));
        }
        carol.accessManagement().setGrants(AccessResource.Agent.of("bank_*"),
                Set.of(AccessGrant.user(runtime.namespaceService().actor(ANNA).email())), AccessAction.USE);
        carol.accessManagement().setGrants(AccessResource.Agent.of("bank_x"),
                Set.of(AccessGrant.user(runtime.namespaceService().actor(BOB).email())), AccessAction.USE);
    }

    /** {@code user}'s list is exactly {@code visible}, and finding each by id and by name, and opening it, agree. */
    private static void seesExactly(LocalManagementRuntime runtime, UserId user, String... visible) {
        var theirs = runtime.in(Scope.of(ACME, user));
        var system = runtime.in(Scope.system(ACME));
        assertThat(theirs.agentManagement().getAgents()).extracting(agent -> agent.definition().name())
                .as(user.value() + "'s list").containsExactlyInAnyOrder(visible);
        for (ManagedAgent agent : system.agentManagement().getAgents()) {
            String name = agent.definition().name();
            boolean sees = List.of(visible).contains(name);
            assertThat(theirs.agentManagement().findAgentById(agent.id())).as(user.value() + " checks " + name)
                    .isEqualTo(sees ? Optional.of(agent) : Optional.empty());
            assertThat(theirs.agentManagement().findAgentByName(name)).as(user.value() + " finds " + name)
                    .isEqualTo(sees ? Optional.of(agent) : Optional.empty());
            if (sees) {
                theirs.openSession(StoredAgents.named(theirs, name)).close();
            } else {
                assertThatThrownBy(() -> theirs.openSession(StoredAgents.named(theirs, name))).as(user.value() + " opens " + name)
                        .isInstanceOf(NotFoundException.class);
            }
        }
    }
}
