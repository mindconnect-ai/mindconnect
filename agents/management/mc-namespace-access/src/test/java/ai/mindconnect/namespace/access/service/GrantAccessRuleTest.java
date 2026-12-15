package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;

/**
 * The grants on a namespace's definitions, through the whole policy: the stored groups the provider names,
 * the rule before the defaults, and the lists the stores are given.
 */
class GrantAccessRuleTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BOB = UserId.of("bob");

    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);
    private final GroupPrincipalResolver resolver = new GroupPrincipalResolver(List.of(
            new NamespaceGroupProvider(() -> Optional.of(namespaces), false)));
    private final RuleAccessPolicy policy = new RuleAccessPolicy(List.of(
            new GrantAccessRule(() -> Optional.of(namespaces)), new SystemAccessRule(),
            new SessionAccessRule(false), new DefinitionAccessRule()), List.of());

    @BeforeEach
    void acme() {
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(ANNA).email(), NamespaceRole.USER);
        namespaces.invite(ACME, CAROL, namespaces.actor(BOB).email(), NamespaceRole.USER);
        namespaces.changeAccess(ACME, ns -> ns
                .withGroup("support", Set.of(namespaces.actor(ANNA).email()))
                .withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "helpdesk", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.TOOL, "bank_*",
                        Set.of(AccessGrant.user(namespaces.actor(BOB).email())))));
    }

    private AccessPrincipal who(UserId user) {
        return resolver.principalOf(Scope.of(ACME, user));
    }

    @Test
    void the_stored_groups_a_user_is_in_are_their_groups_as_a_token_names_them() {
        assertThat(who(ANNA).groups()).containsExactly("group:support");
        assertThat(who(BOB).groups()).isEmpty();
        assertThat(who(CAROL).groups()).contains(AccessPrincipal.NAMESPACE_MANAGER).doesNotContain("group:support");
    }

    @Test
    void a_definition_without_grants_is_open_to_every_member() {
        assertThat(policy.allows(who(BOB), AccessAction.USE, AccessResource.Agent.of("writer"))).isTrue();
        assertThat(policy.allows(who(BOB), AccessAction.USE, AccessResource.Skill.of("helpdesk"))).isTrue();
    }

    @Test
    void a_definition_with_grants_is_for_those_they_name_who_may_read_it_too() {
        AccessResource helpdesk = AccessResource.Agent.of("helpdesk");

        assertThat(policy.allows(who(ANNA), AccessAction.USE, helpdesk)).isTrue();
        assertThat(policy.allows(who(ANNA), AccessAction.READ, helpdesk)).isTrue();
        assertThat(policy.allows(who(ANNA), AccessAction.MANAGE, helpdesk)).as("managing stays the managers'").isFalse();
        assertThat(policy.allows(who(BOB), AccessAction.USE, helpdesk)).isFalse();
        assertThat(policy.allows(who(BOB), AccessAction.READ, helpdesk)).isFalse();
    }

    @Test
    void an_llm_config_and_a_workflow_with_grants_are_for_those_they_name_and_the_managers() {
        namespaces.changeAccess(ACME, ns -> ns
                .withGrant(AccessGrant.of(AccessGrant.Kind.LLM_CONFIG, "opus", Set.of("group:support")))
                .withGrant(AccessGrant.of(AccessGrant.Kind.WORKFLOW, "payroll", Set.of("group:support"))));

        for (AccessResource what : List.of(AccessResource.LlmConfig.of("opus"), AccessResource.Workflow.of("payroll"))) {
            assertThat(policy.allows(who(ANNA), AccessAction.USE, what)).as("%s for anna", what).isTrue();
            assertThat(policy.allows(who(BOB), AccessAction.USE, what)).as("%s for bob", what).isFalse();
            assertThat(policy.allows(who(CAROL), AccessAction.USE, what)).as("%s for the manager", what).isTrue();
        }
        assertThat(policy.allows(who(BOB), AccessAction.USE, AccessResource.LlmConfig.of("haiku"))).isTrue();
        assertThat(policy.allows(who(BOB), AccessAction.USE, AccessResource.Workflow.of("invoices"))).isTrue();
    }

    @Test
    void a_pattern_covers_every_name_it_matches_and_a_person_is_named_by_address() {
        assertThat(policy.allows(who(BOB), AccessAction.USE, AccessResource.Tool.of("bank_transfer"))).isTrue();
        assertThat(policy.allows(who(ANNA), AccessAction.USE, AccessResource.Tool.of("bank_transfer"))).isFalse();
        assertThat(policy.allows(who(ANNA), AccessAction.USE, AccessResource.Tool.of("web_search"))).isTrue();
    }

    @Test
    void managers_and_the_system_are_left_to_the_default_rules() {
        assertThat(policy.allows(who(CAROL), AccessAction.USE, AccessResource.Agent.of("helpdesk"))).isTrue();
        assertThat(policy.allows(who(CAROL), AccessAction.MANAGE, AccessResource.Tool.of("bank_transfer"))).isTrue();
        AccessPrincipal system = resolver.principalOf(Scope.system(ACME));
        assertThat(policy.allows(system, AccessAction.USE, AccessResource.Agent.of("helpdesk"))).isTrue();
    }

    @Test
    void a_grant_narrows_no_list_and_the_check_of_each_leaves_out_what_is_granted_to_others() {
        AccessFilter bobs = policy.filterFor(who(BOB), AccessAction.READ, AccessResource.Agent.class);

        assertThat(new GrantAccessRule(() -> Optional.of(namespaces))
                .narrow(who(BOB), AccessAction.READ, AccessResource.Agent.class)).isEmpty();
        assertThat(bobs.isAll()).as("the store loads every one").isTrue();
        assertThat(policy.allows(who(BOB), AccessAction.READ, AccessResource.Agent.of("helpdesk"))).isFalse();
        assertThat(policy.allows(who(BOB), AccessAction.READ, AccessResource.Agent.of("writer"))).isTrue();
        assertThat(policy.allows(who(ANNA), AccessAction.READ, AccessResource.Agent.of("helpdesk"))).isTrue();
        assertThat(policy.filterFor(who(BOB), AccessAction.READ, AccessResource.Session.class))
                .as("sessions stay filtered in the store").isEqualTo(AccessFilter.ownedBy(BOB));
    }

    @Test
    void one_named_only_for_another_action_may_neither_use_nor_read_it() {
        namespaces.changeAccess(ACME, ns -> ns.withGrant(AccessGrant.of(AccessGrant.Kind.AGENT, "ledger",
                Set.of("group:support")).withAction(AccessAction.WRITE)));
        AccessResource ledger = AccessResource.Agent.of("ledger");

        assertThat(policy.allows(who(ANNA), AccessAction.USE, ledger)).isFalse();
        assertThat(policy.allows(who(ANNA), AccessAction.READ, ledger)).isFalse();
        assertThat(policy.allows(who(BOB), AccessAction.USE, ledger)).isFalse();
        assertThat(policy.allows(who(CAROL), AccessAction.USE, ledger)).isTrue();
    }

    @Test
    void a_grant_given_or_taken_counts_from_the_next_principal_on() {
        AccessPrincipal bob = who(BOB);
        assertThat(policy.allows(bob, AccessAction.USE, AccessResource.Agent.of("helpdesk"))).isFalse();
        namespaces.changeAccess(ACME, ns -> ns.withoutGrants(AccessGrant.Kind.AGENT, "helpdesk"));

        assertThat(policy.allows(who(BOB), AccessAction.USE, AccessResource.Agent.of("helpdesk"))).isTrue();
    }
}
