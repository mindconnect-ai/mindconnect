package ai.mindconnect.agent.admin.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.domain.SessionStatus;

/** A session that waits for someone says so plainly in the table of sessions. */
class SessionTableComponentStatusTest {

    @Test
    void a_session_that_waits_for_an_approval_or_an_answer_says_so() {
        assertThat(SessionTableComponent.status(SessionStatus.NEEDS_APPROVAL)).isEqualTo("Needs approval");
        assertThat(SessionTableComponent.status(SessionStatus.NEEDS_INPUT)).isEqualTo("Needs input");
        assertThat(SessionTableComponent.status(SessionStatus.BUSY)).isEqualTo("BUSY");
        assertThat(SessionTableComponent.status(null)).isEmpty();
    }
}
