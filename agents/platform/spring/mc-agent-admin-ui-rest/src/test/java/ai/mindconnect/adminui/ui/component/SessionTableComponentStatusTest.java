package ai.mindconnect.adminui.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.management.api.domain.ManagedSession;

/** A session that waits for someone says so plainly in the table of sessions. */
class SessionTableComponentStatusTest {

    @Test
    void a_session_that_waits_for_an_approval_or_an_answer_says_so() {
        assertThat(SessionTableComponent.status(ManagedSession.Status.NEEDS_APPROVAL)).isEqualTo("Needs approval");
        assertThat(SessionTableComponent.status(ManagedSession.Status.NEEDS_INPUT)).isEqualTo("Needs input");
        assertThat(SessionTableComponent.status(ManagedSession.Status.BUSY)).isEqualTo("BUSY");
        assertThat(SessionTableComponent.status(null)).isEmpty();
    }
}
