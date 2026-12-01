package ai.mindconnect.agent.session.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * The runtime's session store, put together from the sessions and their
 * messages, each in a repository of its own. It knows no conversation and no
 * message repository: a session's messages are kept as the turns wrote them.
 * What every repository would otherwise repeat is done here once: a message
 * gets its id before it is appended, and a history is put in the order of its
 * places after it is read.
 */
public final class DefaultSessionStore implements SessionStore {

    private final SessionRepository sessions;
    private final SessionMessageRepository messages;

    public DefaultSessionStore(SessionRepository sessions, SessionMessageRepository messages) {
        this.sessions = sessions;
        this.messages = messages;
    }

    @Override
    public void create(Session session) {
        sessions.create(session);
    }

    @Override
    public Optional<Session> find(SessionId sessionId) {
        return sessions.find(sessionId);
    }

    @Override
    public Session update(SessionId sessionId, UnaryOperator<Session> change) {
        return sessions.update(sessionId, change).orElseThrow(() -> missing(sessionId));
    }

    @Override
    public List<TurnMessage> messages(SessionId sessionId) {
        return history(sessionId).stream().map(StoredMessage::message).toList();
    }

    @Override
    public List<StoredMessage> history(SessionId sessionId) {
        return messages.findBySession(sessionId).stream()
                .sorted(Comparator.comparingLong(StoredMessage::sequence)).toList();
    }

    @Override
    public List<TurnMessage> append(SessionId sessionId, List<TurnMessage> added) {
        existing(sessionId);
        List<TurnMessage> identified = added.stream()
                .map(message -> message.id() == null ? message.stored(UUID.randomUUID().toString()) : message)
                .toList();
        return messages.append(sessionId, identified).stream().map(StoredMessage::message).toList();
    }

    @Override
    public void updateMessageMetadata(SessionId sessionId, String messageId,
                                      UnaryOperator<Map<String, Object>> change) {
        existing(sessionId);
        messages.update(sessionId, messageId, message -> new TurnMessage(message.id(), message.turnId(),
                        message.type(), message.content(), message.toolCalls(), change.apply(message.metadata())))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Session " + sessionId.value() + " has no message " + messageId));
    }

    @Override
    public int deleteMessages(SessionId sessionId, long from, long to) {
        existing(sessionId);
        return messages.deleteRange(sessionId, from, to);
    }

    @Override
    public void deleteMessages(SessionId sessionId) {
        messages.deleteBySession(sessionId);
    }

    @Override
    public SessionSteering steering(SessionId sessionId) {
        return sessions.findSteering(sessionId);
    }

    @Override
    public SessionSteering updateSteering(SessionId sessionId, UnaryOperator<SessionSteering> change) {
        existing(sessionId);
        return sessions.updateSteering(sessionId, change);
    }

    private void existing(SessionId sessionId) {
        sessions.find(sessionId).orElseThrow(() -> missing(sessionId));
    }

    private static IllegalArgumentException missing(SessionId sessionId) {
        return new IllegalArgumentException("There is no session " + sessionId.value());
    }
}
