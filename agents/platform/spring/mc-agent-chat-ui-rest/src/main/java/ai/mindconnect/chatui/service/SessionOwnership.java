package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import java.util.Optional;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Answers whether a session is the caller's chat. A session id travels in
 * URLs, logs and the DOM, so the id alone must not open a chat; a session that
 * is not the caller's is reported as not existing.
 *
 * <p>A channel ({@code msg-list-<sessionId>}) is owned exactly when the
 * session it names is.
 */
@Component
public class SessionOwnership {

    /** The channel prefix the chat page uses for its message list stream. */
    public static final String CHANNEL_PREFIX = "msg-list-";

    /** The user every request runs as when no principal is present. */
    public static final String ANONYMOUS_USER = "mc_user";

    private final PluginRegistry registry;

    public SessionOwnership(PluginRegistry registry) {
        this.registry = registry;
    }

    public Optional<ManagedSession> owned(SessionId sessionId, OidcUser user) {
        return registry.get(SessionManagement.class)
                .find(sessionId)
                .filter(session -> owns(session, user));
    }

    public Optional<ManagedSession> ownedByChannel(String channelId, OidcUser user) {
        return sessionIdOf(channelId).flatMap(id -> owned(id, user));
    }

    public static boolean owns(ManagedSession session, OidcUser user) {
        String caller = userIdOf(user);
        return caller != null && !caller.isBlank() && session.isOwnedBy(UserId.of(caller));
    }

    /** The caller's user id: the OIDC preferred username, or the fixed dev user without a principal. */
    public static String userIdOf(OidcUser user) {
        return user == null ? ANONYMOUS_USER : user.getPreferredUsername();
    }

    public static SessionId idOf(ManagedSession session) {
        return session.id();
    }

    public static String channelOf(SessionId sessionId) {
        return CHANNEL_PREFIX + sessionId.value();
    }

    /** The session a chat channel belongs to; empty for any other channel shape. */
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
