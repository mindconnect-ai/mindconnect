package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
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

    private final SessionAccess sessionAccess;

    public SessionOwnership(ManagementRuntime runtime) {
        this.sessionAccess = new SessionAccess(runtime, new Oversight(runtime));
    }

    public Optional<ManagedSessionHandle> owned(SessionId sessionId, UserId user) {
        return sessionAccess.owned(sessionId, user);
    }

    public Optional<ManagedSession> ownedSession(SessionId sessionId, UserId user) {
        return sessionAccess.ownedSession(sessionId, user);
    }

    public Optional<ManagedSession> ownedByChannel(String channelId, UserId user) {
        return sessionIdOf(channelId).flatMap(id -> ownedSession(id, user));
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
