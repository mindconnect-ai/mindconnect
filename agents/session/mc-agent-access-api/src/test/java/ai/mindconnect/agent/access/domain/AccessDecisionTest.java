package ai.mindconnect.agent.access.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/** What an audit keeps beside the refusals: a user let at what belongs to another user. */
class AccessDecisionTest {

    private static final Scope ACME = Scope.of(new Namespace("acme"));
    private static final UserId ANNA = UserId.of("anna");
    private static final AccessResource ANNAS = AccessResource.Session.of(SessionId.of("s-1"), ANNA);

    @Test
    void a_user_let_at_another_users_session_reaches_a_foreign_resource() {
        AccessPrincipal carol = AccessPrincipal.of(ACME.withUser(UserId.of("carol")), Set.of(AccessPrincipal.NAMESPACE_OVERSEER));

        assertThat(AccessDecision.of(carol, AccessAction.READ, ANNAS, true).reachesForeignResource()).isTrue();
        assertThat(AccessDecision.of(carol, AccessAction.WRITE, ANNAS, false).reachesForeignResource()).isFalse();
    }

    @Test
    void the_owner_the_system_and_what_the_namespace_shares_are_not_foreign() {
        assertThat(AccessDecision.of(AccessPrincipal.of(ACME.withUser(ANNA)), AccessAction.WRITE, ANNAS, true)
                .reachesForeignResource()).isFalse();
        assertThat(AccessDecision.of(AccessPrincipal.of(Scope.system(ACME.namespace())), AccessAction.DELETE, ANNAS, true)
                .reachesForeignResource()).isFalse();
        assertThat(AccessDecision.of(AccessPrincipal.of(ACME.withUser(ANNA)), AccessAction.USE,
                AccessResource.Agent.of("assistant"), true).reachesForeignResource()).isFalse();
    }

    @Test
    void the_system_is_marked_and_a_principal_without_a_user_that_is_not_is_nobody() {
        AccessPrincipal system = AccessPrincipal.of(Scope.system(ACME.namespace()));
        AccessPrincipal nobody = AccessPrincipal.of(ACME);

        assertThat(system.isSystem()).isTrue();
        assertThat(system.isNobody()).isFalse();
        assertThat(system.is(null)).isFalse();
        assertThat(system.withGroup("support").groups()).containsExactly("support");
        assertThat(system.withGroup("support").isSystem()).isTrue();
        assertThat(nobody.isSystem()).isFalse();
        assertThat(nobody.isNobody()).isTrue();
        assertThat(nobody.is(null)).isFalse();
        assertThat(AccessPrincipal.of(ACME.withUser(ANNA)).isNobody()).isFalse();
        assertThat(AccessPrincipal.of(ACME.withUser(ANNA), Set.of(AccessPrincipal.INSTALLATION_ADMIN)).managesNamespace()).isTrue();
        assertThat(AccessPrincipal.of(ACME.withUser(ANNA), Set.of(AccessPrincipal.INSTALLATION_ADMIN)).overseesNamespace()).isTrue();
    }
}
