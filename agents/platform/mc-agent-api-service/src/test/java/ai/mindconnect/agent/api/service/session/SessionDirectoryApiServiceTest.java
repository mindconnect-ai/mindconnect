package ai.mindconnect.agent.api.service.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.port.in.TurnService;

/** A chat's directories are changed through the runtime's session management; a session it does not show is not found. */
class SessionDirectoryApiServiceTest {

    private final SessionFixture sessions = new SessionFixture();
    private final SessionDirectoryApiService service = new SessionDirectoryApiService(sessions.runtime());

    @TempDir
    Path dir;

    SessionDirectoryApiServiceTest() {
        when(sessions.runtime().turnService()).thenReturn(mock(TurnService.class));
    }

    @Test
    void the_change_is_saved_and_absent_additional_directories_stay() {
        ManagedSession session = sessions.open("alice", null);

        SessionSummary changed = service.changeDirectories(session.id(),
                new ChangeDirectoriesRequest(dir.toString(), null));

        assertThat(changed.workingDirectory()).isEqualTo(dir.toString());
        assertThat(changed.additionalDirectories()).isEqualTo(List.of());
    }

    @Test
    void a_session_that_is_not_there_is_not_found_and_nothing_changes() {
        assertThatThrownBy(() -> service.changeDirectories(SessionId.random(),
                new ChangeDirectoriesRequest(dir.toString(), List.of())))
                .isInstanceOfSatisfying(RequestRefusedException.class,
                        e -> assertThat(e.reason()).isEqualTo(RequestRefusedException.Reason.NOT_FOUND));
        verify(sessions.management(), never()).changeDirectories(any(), any());
    }
}
