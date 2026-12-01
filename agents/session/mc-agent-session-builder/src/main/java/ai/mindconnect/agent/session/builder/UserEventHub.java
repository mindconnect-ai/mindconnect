package ai.mindconnect.agent.session.builder;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.channel.Channel;
import ai.mindconnect.channel.ChannelRegistry;

/**
 * Hands each user the events of all their sessions. Contributed to the runtime as a listener, it
 * hears every session — one opened after a user subscribed, a sub-agent's, which belongs to the
 * caller's user — and passes each event on to the channel of the session's user.
 *
 * <p>A channel gives each listener a queue and a thread of its own, so a slow listener costs the
 * turn nothing and hears in the order things happened.
 */
final class UserEventHub implements SessionEventListener {

    private static final Duration IDLE = Duration.ofMinutes(10);

    private final Supplier<SessionStore> sessions;
    private final Supplier<ScopeSupplier> scope;
    private final ChannelRegistry channelRegistry = new ChannelRegistry().withIdleEviction(IDLE);
    /** The user of each session, by namespace and id: a session's user never changes. */
    private final Map<String, UserId> userOfSession = new ConcurrentHashMap<>();

    UserEventHub(Supplier<SessionStore> sessions, Supplier<ScopeSupplier> scope) {
        this.sessions = sessions;
        this.scope = scope;
    }

    Subscription subscribe(UserId user, SessionEventListener listener) {
        Channel<SessionEvent> channel = channelRegistry.channel(user.value());
        return channel.subscribe(channel.lastSeq(), event -> listener.onEvent(event.value()))::close;
    }

    @Override
    public void onEvent(SessionEvent event) {
        // Nobody listens: no session is looked up.
        if (channelRegistry.size() == 0) {
            return;
        }
        UserId user = userOf(event.sessionId());
        if (user != null) {
            channelRegistry.<SessionEvent>find(user.value()).ifPresent(channel -> channel.publish(event));
        }
    }

    /** Lets go of the user kept for a session that is gone, in the namespace current now. */
    void forget(Session session) {
        userOfSession.remove(scope.get().namespace().value() + "/" + session.id().value());
    }

    /** {@code null} for a session nobody owns, which no user hears. */
    private UserId userOf(SessionId sessionId) {
        // Told in the namespace the event happened in: the same session id elsewhere is another session.
        return userOfSession.computeIfAbsent(scope.get().namespace().value() + "/" + sessionId.value(),
                key -> sessions.get().find(sessionId).map(Session::userId).orElse(null));
    }
}
