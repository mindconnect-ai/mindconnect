package ai.mindconnect.agent.admin.ui.session;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.domain.SessionStatus;

/** A session that waits for someone says so plainly in the table of sessions. */
class SessionTableComponentStatusTest {

    @Test
    void a_session_that_waits_for_an_approval_or_an_answer_says_so() {
        assertThat(SessionTableComponent.statusColumnText(SessionStatus.NEEDS_APPROVAL)).isEqualTo("Needs approval");
        assertThat(SessionTableComponent.statusColumnText(SessionStatus.NEEDS_INPUT)).isEqualTo("Needs input");
        assertThat(SessionTableComponent.statusColumnText(SessionStatus.BUSY)).isEqualTo("BUSY");
        assertThat(SessionTableComponent.statusColumnText(null)).isEmpty();
    }
}
