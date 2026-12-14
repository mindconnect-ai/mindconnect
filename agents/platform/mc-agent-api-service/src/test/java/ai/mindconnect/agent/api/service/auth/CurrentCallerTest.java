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
class CurrentCallerTest {

    private static CurrentCaller currentCaller(CurrentUserResolver resolver, boolean authEnabled) {
        return new CurrentCaller(() -> Optional.ofNullable(resolver), authEnabled, "dev");
    }

    @Test
    void theHostsResolverDecides() {
        assertThat(currentCaller(() -> Optional.of(UserId.of("alice")), true).current())
                .contains(UserId.of("alice"));
        assertThat(currentCaller(Optional::empty, false).current()).isEmpty();
    }

    @Test
    void withoutAResolverTheDevUserExistsOnlyWhileAuthenticationIsOff() {
        assertThat(currentCaller(null, false).require()).isEqualTo(UserId.of("dev"));

        CurrentCaller closed = currentCaller(null, true);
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
        var access = new SessionAccess(sessions.runtime(), new CallerAccess(sessions.runtime()));

        assertThat(access.requireOwnedOrAdministered(id, UserId.of("alice"))).isEqualTo(alices);
        assertThat(access.openForWriting(id, UserId.of("bob"))).isEmpty();
        assertThatThrownBy(() -> access.requireOwnedOrAdministered(id, UserId.of("bob")))
                .isInstanceOfSatisfying(RequestRefusedException.class,
                        e -> assertThat(e.reason()).isEqualTo(RequestRefusedException.Reason.NOT_FOUND));
        assertThat(access.openForWriting(SessionId.random(), UserId.of("alice"))).isEmpty();
    }
}
