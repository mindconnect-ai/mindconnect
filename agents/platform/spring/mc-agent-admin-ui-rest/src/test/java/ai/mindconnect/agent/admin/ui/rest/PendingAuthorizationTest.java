package ai.mindconnect.agent.admin.ui.rest;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Admin UI provider sign-in: an attempt is claimed once, with the state this session generated, while fresh. */
class PendingAuthorizationTest {

    private static final Instant STARTED = Instant.parse("2026-12-01T10:00:00Z");

    private final MockHttpServletRequest request = new MockHttpServletRequest();

    {
        new PendingAuthorization("google", "google", "the-state", "verifier", "https://mc.example.com/cb", STARTED,
                null).rememberOn(request);
    }

    @Test
    void claiming_takes_the_attempt_off_the_session_so_a_code_cannot_be_replayed() {
        assertThat(PendingAuthorization.claim(request, "the-state", STARTED.plusSeconds(5))).isNotNull();

        assertThat(PendingAuthorization.claim(request, "the-state", STARTED.plusSeconds(6))).isNull();
    }

    @Test
    void a_state_this_session_did_not_generate_is_refused_and_uses_the_attempt_up() {
        assertThat(PendingAuthorization.claim(request, "forged-state", STARTED.plusSeconds(5))).isNull();

        assertThat(PendingAuthorization.claim(request, "the-state", STARTED.plusSeconds(6))).isNull();
    }

    @Test
    void a_callback_without_a_state_is_refused() {
        assertThat(PendingAuthorization.claim(request, null, STARTED.plusSeconds(5))).isNull();
    }

    @Test
    void an_attempt_older_than_its_lifetime_is_too_late_to_trust() {
        assertThat(PendingAuthorization.claim(request, "the-state", STARTED.plus(PendingAuthorization.LIFETIME)))
                .isNull();
    }

    @Test
    void a_browser_without_a_session_has_nothing_to_claim() {
        assertThat(PendingAuthorization.claim(new MockHttpServletRequest(), "the-state", STARTED)).isNull();
    }
}
