package ai.mindconnect.agent.chat.ui.component;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** A history row says the most urgent thing about its chat in place of its age. */
class ChatShellComponentBadgeTest {

    /** A chat as the management API lists it. */
    private static ManagedSession chat(SessionId id, SessionStatus status, Instant startedAt) {
        return new ManagedSession(id,
                ai.mindconnect.agent.UserId.of("ada"), Optional.empty(), Optional.empty(), Optional.empty(), ManagedSession.CHAT,
                status, SessionDirectories.NONE, startedAt, java.util.Map.of());
    }

    private final SessionId id = SessionId.random();
    private final Instant startedAt = Instant.now().minusSeconds(3 * 3600);
    private final Set<SessionId> it = Set.of(id);
    private final Set<SessionId> none = Set.of();

    @Test
    void anApprovalBeatsAQuestionBeatsRunningBeatsNewBeatsAge() {
        assertThat(ChatShellComponent.badge(chat(id, SessionStatus.NEEDS_APPROVAL, startedAt), it, it))
                .isEqualTo(ChatShellComponent.BADGE_NEEDS_APPROVAL);
        assertThat(ChatShellComponent.badge(chat(id, SessionStatus.NEEDS_INPUT, startedAt), it, it))
                .isEqualTo(ChatShellComponent.BADGE_NEEDS_INPUT);
        assertThat(ChatShellComponent.badge(chat(id, SessionStatus.IDLE, startedAt), it, it))
                .isEqualTo(ChatShellComponent.BADGE_RUNNING);
        assertThat(ChatShellComponent.badge(chat(id, SessionStatus.BUSY, startedAt), none, none))
                .isEqualTo(ChatShellComponent.BADGE_RUNNING);
        assertThat(ChatShellComponent.badge(chat(id, SessionStatus.IDLE, startedAt), none, it))
                .isEqualTo(ChatShellComponent.BADGE_NEW);
        assertThat(ChatShellComponent.badge(chat(id, SessionStatus.IDLE, startedAt), none, none))
                .isEqualTo("3h");
    }
}
