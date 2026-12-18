package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/** The rules are asked in order; the first that does not abstain decides, and no decision is a no. */
class RuleAccessPolicyTest {

    private static final AccessPrincipal ANNA = AccessPrincipal.of(Scope.of(new Namespace("acme"), UserId.of("anna")));
    private static final AccessResource SKILL = AccessResource.Skill.of("pdf");

    private static AccessRule always(AccessVote vote) {
        return (who, action, what) -> vote;
    }

    @Test
    void the_first_rule_that_does_not_abstain_decides() {
        assertThat(new RuleAccessPolicy(List.of(always(AccessVote.ABSTAIN), always(AccessVote.ALLOW),
                always(AccessVote.DENY)), List.of()).allows(ANNA, AccessAction.READ, SKILL)).isTrue();
        assertThat(new RuleAccessPolicy(List.of(always(AccessVote.DENY), always(AccessVote.ALLOW)), List.of())
                .allows(ANNA, AccessAction.READ, SKILL)).isFalse();
    }

    @Test
    void where_no_rule_decides_the_answer_is_no() {
        assertThat(new RuleAccessPolicy(List.of(always(AccessVote.ABSTAIN)), List.of())
                .allows(ANNA, AccessAction.READ, SKILL)).isFalse();
        assertThat(new RuleAccessPolicy(List.of(), List.of()).allows(ANNA, AccessAction.READ, SKILL)).isFalse();
    }

    @Test
    void require_refuses_with_access_denied_naming_who_what_and_how() {
        RuleAccessPolicy policy = new RuleAccessPolicy(List.of(), List.of());

        assertThatThrownBy(() -> policy.require(ANNA, AccessAction.MANAGE, SKILL))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("anna in acme may not manage");
    }

    @Test
    void every_decision_is_told_to_every_listener_and_a_failing_listener_changes_nothing() {
        List<AccessDecision> told = new ArrayList<>();
        RuleAccessPolicy policy = new RuleAccessPolicy(List.of(always(AccessVote.ALLOW)), List.of(
                decision -> {
                    throw new IllegalStateException("the audit store is down");
                }, told::add));

        assertThat(policy.allows(ANNA, AccessAction.USE, SKILL)).isTrue();
        assertThat(told).containsExactly(AccessDecision.of(ANNA, AccessAction.USE, SKILL, true));
    }
}
