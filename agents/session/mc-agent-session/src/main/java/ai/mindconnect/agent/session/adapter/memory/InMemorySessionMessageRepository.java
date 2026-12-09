package ai.mindconnect.agent.session.adapter.memory;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.scope.ScopeSupplier;

/** Sessions' messages that live as long as the process: for a library user who keeps nothing, and for tests. */
public final class InMemorySessionMessageRepository implements SessionMessageRepository {

    /** A session id means something only within its namespace. */
    private record Key(String namespace, SessionId sessionId) { }

    /** A session's messages and the last place given, which a removal does not take back. */
    private static final class MessageLog {
        private final List<StoredMessage> stored = new ArrayList<>();
        private long lastPlace;
    }

    private final Map<Key, MessageLog> sessions = new ConcurrentHashMap<>();
    private final ScopeSupplier scope;
    private final Clock clock;

    public InMemorySessionMessageRepository(ScopeSupplier scope, Clock clock) {
        this.scope = scope;
        this.clock = clock;
    }

    private Key key(SessionId session) {
        return new Key(scope.namespace().value(), session);
    }

    @Override
    public List<StoredMessage> findBySession(SessionId session) {
        MessageLog messageLog = sessions.get(key(session));
        if (messageLog == null) {
            return List.of();
        }
        synchronized (messageLog) {
            return List.copyOf(messageLog.stored);
        }
    }

    @Override
    public List<StoredMessage> findByTurn(SessionId session, TurnId turn) {
        return findBySession(session).stream().filter(stored -> turn.equals(stored.message().turnId())).toList();
    }

    @Override
    public List<StoredMessage> append(SessionId session, List<TurnMessage> added) {
        MessageLog messageLog = sessions.computeIfAbsent(key(session), key -> new MessageLog());
        synchronized (messageLog) {
            List<StoredMessage> stored = new ArrayList<>();
            for (TurnMessage message : added) {
                stored.add(new StoredMessage(message, ++messageLog.lastPlace, clock.instant()));
            }
            messageLog.stored.addAll(stored);
            return stored;
        }
    }

    @Override
    public void restore(SessionId session, List<StoredMessage> restored) {
        MessageLog messageLog = sessions.computeIfAbsent(key(session), key -> new MessageLog());
        synchronized (messageLog) {
            for (StoredMessage message : restored) {
                messageLog.stored.add(message);
                messageLog.lastPlace = Math.max(messageLog.lastPlace, message.sequence());
            }
        }
    }

    @Override
    public Optional<StoredMessage> update(SessionId session, String messageId, UnaryOperator<TurnMessage> change) {
        MessageLog messageLog = sessions.get(key(session));
        if (messageLog == null) {
            return Optional.empty();
        }
        synchronized (messageLog) {
            for (int i = 0; i < messageLog.stored.size(); i++) {
                StoredMessage stored = messageLog.stored.get(i);
                if (messageId.equals(stored.message().id())) {
                    StoredMessage changed = new StoredMessage(change.apply(stored.message()), stored.sequence(),
                            stored.storedAt());
                    messageLog.stored.set(i, changed);
                    return Optional.of(changed);
                }
            }
            return Optional.empty();
        }
    }

    @Override
    public int deleteRange(SessionId session, long from, long to) {
        MessageLog messageLog = sessions.get(key(session));
        if (messageLog == null) {
            return 0;
        }
        synchronized (messageLog) {
            int before = messageLog.stored.size();
            messageLog.stored.removeIf(stored -> stored.sequence() >= from && stored.sequence() <= to);
            return before - messageLog.stored.size();
        }
    }

    @Override
    public void deleteBySession(SessionId session) {
        sessions.remove(key(session));
    }
}
