package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Which chat {@code /chat} opens. The one this browser last had on screen,
 * as long as the user still has it; otherwise the most recently started one
 * that has been used: somebody wrote in it.
 */
final class ChatLanding {

    static final int MAX_LOOKS = 20;

    private ChatLanding() {}

    static Optional<SessionId> pick(List<ManagedSession> newestFirst, SessionId lastShown,
                                    Predicate<ManagedSession> used) {
        if (lastShown != null
                && newestFirst.stream().anyMatch(chat -> lastShown.value().equals(chat.id().value()))) {
            return Optional.of(lastShown);
        }
        return newestFirst.stream().limit(MAX_LOOKS)
                .filter(chat -> titled(chat) || used.test(chat))
                .map(chat -> chat.id())
                .findFirst();
    }

    private static boolean titled(ManagedSession chat) {
        return chat.title().filter(title -> !title.isBlank()).isPresent();
    }
}
