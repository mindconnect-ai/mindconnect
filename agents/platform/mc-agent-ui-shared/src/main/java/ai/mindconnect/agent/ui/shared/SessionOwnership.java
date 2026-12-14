package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;

import java.util.Optional;

/**
 * Chat UI: decides whether a session or its message-list channel is the caller's chat, and opens it for the caller;
 * one that is not is reported as not existing.
 */
public class SessionOwnership {

    public static final String CHANNEL_PREFIX = "msg-list-";

    private final SessionAccess sessionAccess;

    public SessionOwnership(LocalManagementRuntime runtime) {
        this.sessionAccess = new SessionAccess(runtime, new CallerAccess(runtime));
    }

    public Optional<ManagedSessionHandle> openForWriting(SessionId sessionId, UserId user) {
        return sessionAccess.openForWriting(sessionId, user);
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
