package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.SessionId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A folder is named by its own name; the chat's own directory not by its session id. */
class DirectoryLabelTest {

    @Test
    void aRootIsNamedByItsPath() {
        assertThat(DirectoryLabel.lastPathSegment("/srv/users/u/app")).isEqualTo("app");
        assertThat(DirectoryLabel.lastPathSegment("/")).isEqualTo("/");
    }

    @Test
    void theChatsOwnDirectoryIsNotNamedByItsSessionId() {
        SessionId session = SessionId.random();

        assertThat(DirectoryLabel.label("/home/u/sessions/" + session.value(), session))
                .isEqualTo(DirectoryLabel.SESSION_DIR);
        assertThat(DirectoryLabel.label("/srv/users/u/app", session)).isEqualTo("app");
    }
}
