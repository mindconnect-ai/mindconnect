package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The caller comes from the host's resolver; without one there is a dev user
 * only while authentication is off. Sessions open only for their owner.
 */
class CurrentUsersTest {

    private static CurrentUsers currentUsers(CurrentUserResolver resolver, boolean authEnabled) {
        return new CurrentUsers(() -> Optional.ofNullable(resolver), authEnabled, "dev");
    }

    @Test
    void theHostsResolverDecides() {
        assertThat(currentUsers(() -> Optional.of(UserId.of("alice")), true).current())
                .contains(UserId.of("alice"));
        assertThat(currentUsers(Optional::empty, false).current()).isEmpty();
    }

    @Test
    void withoutAResolverTheDevUserExistsOnlyWhileAuthenticationIsOff() {
        assertThat(currentUsers(null, false).require()).isEqualTo(UserId.of("dev"));

        CurrentUsers closed = currentUsers(null, true);
        assertThat(closed.current()).isEmpty();
        assertThatThrownBy(closed::require)
                .isInstanceOfSatisfying(RequestRefusedException.class,
                        e -> assertThat(e.reason()).isEqualTo(RequestRefusedException.Reason.UNAUTHENTICATED));
    }

    @Test
    void aSessionOpensOnlyForItsOwner() {
        var sessions = new SessionFixture();
        var alices = sessions.open("alice", null);
        var id = alices.id();
        var access = new SessionAccess(sessions.runtime(), new Oversight(sessions.runtime()));

        assertThat(access.requireOwnedOrAdministered(id, UserId.of("alice"))).isEqualTo(alices);
        assertThat(access.owned(id, UserId.of("bob"))).isEmpty();
        assertThatThrownBy(() -> access.requireOwnedOrAdministered(id, UserId.of("bob")))
                .isInstanceOfSatisfying(RequestRefusedException.class,
                        e -> assertThat(e.reason()).isEqualTo(RequestRefusedException.Reason.NOT_FOUND));
        assertThat(access.owned(SessionId.random(), UserId.of("alice"))).isEmpty();
    }
}
