package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

import java.util.Optional;

/**
 * Chat UI: decides whether a session or its message-list channel is the caller's chat, and opens it for the caller;
 * one that is not is reported as not existing.
 */
public class SessionOwnership {

    public static final String CHANNEL_PREFIX = "msg-list-";

    private final ManagementRuntime runtime;

    public SessionOwnership(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public Optional<ManagedSessionHandle> openForWriting(SessionId sessionId, UserId user) {
        if (user == null) {
            return Optional.empty();
        }
        return runtime.sessionManagement().findSession(sessionId)
                .filter(session -> runtime.accessGuard().allows(user, AccessAction.WRITE,
                        AccessResource.Session.of(session.id(), session.userId())))
                .flatMap(session -> runtime.openExistingSession(session.id()));
    }

    public Optional<ManagedSession> findForWriting(SessionId sessionId, UserId user) {
        return openForWriting(sessionId, user).map(ManagedSessionHandle::getManagedSession);
    }

    public Optional<ManagedSession> findForWritingByChannel(String channelId, UserId user) {
        return sessionIdOf(channelId).flatMap(id -> findForWriting(id, user));
    }

    public static String channelOf(SessionId sessionId) {
        return CHANNEL_PREFIX + sessionId.value();
    }

    public static Optional<SessionId> sessionIdOf(String channelId) {
        if (channelId == null || !channelId.startsWith(CHANNEL_PREFIX)) {
            return Optional.empty();
        }
        try {
            return Optional.of(SessionId.of(channelId.substring(CHANNEL_PREFIX.length())));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
