package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.api.service.SessionFixture;

import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** One way to change a chat's directories, for the REST API and the chat UI: only where users may choose them. */
class SessionDirectoryApiServiceTest {

    private final SessionFixture sessions = new SessionFixture();

    @TempDir
    Path dir;

    @Test
    void where_users_may_choose_the_change_is_saved() {
        ManagedSession session = sessions.open("alice", null);

        ManagedSession changed = new SessionDirectoryApiService(WorkingDirPolicy.unrestricted(), sessions.registry())
                .changeDirectories(session.id(), new SessionDirectories(Optional.of(dir), List.of()));

        assertThat(changed.directories().workingDirectory()).contains(dir);
    }

    @Test
    void where_choosing_is_switched_off_nothing_reaches_the_session() {
        ManagedSession session = sessions.open("alice", null);

        assertThatThrownBy(() -> new SessionDirectoryApiService(WorkingDirPolicy.unrestricted().withChoice(false),
                sessions.registry()).changeDirectories(session.id(), SessionDirectories.NONE))
                .isInstanceOf(IllegalArgumentException.class);
        verify(sessions.management(), never()).changeDirectories(any(), any());
    }
}
