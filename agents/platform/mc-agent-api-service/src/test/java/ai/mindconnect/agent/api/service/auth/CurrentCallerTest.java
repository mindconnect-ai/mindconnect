package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The caller comes from the host's resolver; without one there is a dev user
 * only while authentication is off.
 */
class CurrentCallerTest {

    private static CurrentCaller currentCaller(CurrentUserResolver resolver, boolean authEnabled) {
        return new CurrentCaller(Optional.ofNullable(resolver), authEnabled, "dev");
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
}
