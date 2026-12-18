package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/** What the policy narrows a list to: the default rules, a rule that narrows itself, one that cannot. */
class AccessFilterCompositionTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final AccessPrincipal SYSTEM = AccessPrincipal.of(Scope.system(ACME));
    private static final AccessPrincipal USER = AccessPrincipal.of(Scope.of(ACME, ANNA));
    private static final AccessPrincipal OVERSEER = AccessPrincipal.of(Scope.of(ACME, UserId.of("olga")),
            Set.of(AccessPrincipal.NAMESPACE_OVERSEER));
    private static final AccessPrincipal MANAGER = AccessPrincipal.of(Scope.of(ACME, UserId.of("max")),
            Set.of(AccessPrincipal.NAMESPACE_MANAGER));

    private static AccessPolicy policy(List<AccessRule> before) {
        List<AccessRule> rules = new java.util.ArrayList<>(before);
        rules.addAll(DefaultAccessRules.of(false));
        return new RuleAccessPolicy(rules, List.of());
    }

    @Test
    void by_the_default_rules_a_user_lists_their_own_sessions_an_overseer_and_the_system_every_one() {
        AccessPolicy policy = policy(List.of());

        assertThat(policy.filterFor(USER, AccessAction.READ, AccessResource.Session.class))
                .isEqualTo(AccessFilter.ownedBy(ANNA));
        assertThat(policy.filterFor(OVERSEER, AccessAction.READ, AccessResource.Session.class))
                .isEqualTo(AccessFilter.all());
        assertThat(policy.filterFor(OVERSEER, AccessAction.WRITE, AccessResource.Session.class))
                .as("an overseer writes only their own").isEqualTo(AccessFilter.ownedBy(UserId.of("olga")));
        assertThat(policy.filterFor(MANAGER, AccessAction.READ, AccessResource.Session.class))
                .as("a manager is a user to sessions").isEqualTo(AccessFilter.ownedBy(UserId.of("max")));
        assertThat(policy.filterFor(SYSTEM, AccessAction.READ, AccessResource.Session.class))
                .isEqualTo(AccessFilter.all());
    }

    @Test
    void by_the_default_rules_every_user_lists_every_agent_and_only_a_manager_manages_them() {
        AccessPolicy policy = policy(List.of());

        assertThat(policy.filterFor(USER, AccessAction.READ, AccessResource.Agent.class)).isEqualTo(AccessFilter.all());
        assertThat(policy.filterFor(USER, AccessAction.MANAGE, AccessResource.Agent.class))
                .isEqualTo(AccessFilter.ownedBy(ANNA));
        assertThat(policy.filterFor(MANAGER, AccessAction.MANAGE, AccessResource.Agent.class))
                .isEqualTo(AccessFilter.all());
    }

    @Test
    void a_rule_that_narrows_itself_adds_what_it_allows() {
        AccessRule ownersFriends = new AccessRule() {
            @Override
            public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
                return AccessVote.ABSTAIN;
            }

            @Override
            public Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
                return Optional.of(AccessFilter.keys(Set.of("shared-1")));
            }
        };

        assertThat(policy(List.of(ownersFriends)).filterFor(USER, AccessAction.READ, AccessResource.Session.class))
                .isEqualTo(AccessFilter.anyOf(List.of(AccessFilter.ownedBy(ANNA), AccessFilter.keys(Set.of("shared-1")))));
    }

    @Test
    void a_rule_that_cannot_say_makes_the_list_every_one_imprecise_and_the_check_behind_it_decides() {
        AccessRule denyAll = (who, action, what) -> AccessVote.DENY;
        AccessPolicy policy = policy(List.of(denyAll));

        AccessFilter filter = policy.filterFor(USER, AccessAction.READ, AccessResource.Session.class);

        assertThat(filter).isEqualTo(AccessFilter.allImprecise());
        assertThat(policy.allows(USER, AccessAction.READ, AccessResource.Session.ofOwner(ANNA)))
                .as("the check of each one still refuses").isFalse();
    }

    @Test
    void a_policy_of_its_own_that_cannot_say_lists_every_one_imprecise() {
        AccessPolicy own = (who, action, what) -> who.isSystem();

        assertThat(own.filterFor(USER, AccessAction.READ, AccessResource.Session.class))
                .isEqualTo(AccessFilter.allImprecise());
    }

    @Test
    void the_scoped_filter_resolves_the_principal_once_per_binding_and_again_for_the_next() {
        AtomicInteger resolved = new AtomicInteger();
        AtomicReference<Scope> bound = new AtomicReference<>(Scope.of(ACME, ANNA));
        ScopedAccessFilterSupplier filter = new ScopedAccessFilterSupplier(bound::get, scope -> {
            resolved.incrementAndGet();
            return AccessPrincipal.of(scope);
        }, policy(List.of()));

        filter.filterFor(AccessAction.READ, AccessResource.Session.class);
        filter.filterFor(AccessAction.READ, AccessResource.Agent.class);
        assertThat(resolved).as("the same binding").hasValue(1);

        bound.set(Scope.of(ACME, ANNA));
        assertThat(filter.filterFor(AccessAction.READ, AccessResource.Session.class)).isEqualTo(AccessFilter.ownedBy(ANNA));
        assertThat(resolved).as("an equal scope bound anew is another request").hasValue(2);

        bound.set(Scope.system(ACME));
        assertThat(filter.filterFor(AccessAction.READ, AccessResource.Session.class)).isEqualTo(AccessFilter.all());
    }

    @Test
    void a_rule_on_one_kind_does_not_count_for_the_lists_of_another_and_is_not_asked_about_it() {
        AccessRule onTools = AccessRule.on(AccessResource.Tool.class, (who, action, tool) -> AccessVote.DENY);
        AccessPolicy policy = policy(List.of(onTools));

        assertThat(onTools.concerns()).containsExactly(AccessResource.Tool.class);
        assertThat(policy.filterFor(USER, AccessAction.READ, AccessResource.Session.class))
                .isEqualTo(AccessFilter.ownedBy(ANNA));
        assertThat(policy.filterFor(USER, AccessAction.USE, AccessResource.Tool.class))
                .isEqualTo(AccessFilter.allImprecise());
        assertThat(policy.allows(USER, AccessAction.USE, AccessResource.Tool.of("clock"))).isFalse();
        assertThat(policy.allows(USER, AccessAction.READ, AccessResource.Session.ofOwner(ANNA))).isTrue();
        assertThat(((AccessRule) (who, action, what) -> AccessVote.ABSTAIN).concerns())
                .as("a rule of its own concerns every kind").isEqualTo(AccessRule.EVERY_KIND)
                .contains(AccessResource.Session.class, AccessResource.Agent.class, AccessResource.Tool.class);
    }
}
