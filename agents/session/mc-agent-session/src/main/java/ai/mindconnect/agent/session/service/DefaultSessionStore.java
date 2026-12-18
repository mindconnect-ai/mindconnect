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
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.common.NotFoundException;

/**
 * The runtime's session store, put together from the sessions and their
 * messages, each in a repository of its own.
 * What every repository would otherwise repeat is done here once: a message
 * gets its id before it is appended, and a history is put in the order of its
 * sequence after it is read.
 */
public final class DefaultSessionStore implements SessionStore {

    private final SessionRepository sessionRepository;
    private final SessionMessageRepository sessionMessageRepository;

    public DefaultSessionStore(SessionRepository sessionRepository, SessionMessageRepository sessionMessageRepository) {
        this.sessionRepository = sessionRepository;
        this.sessionMessageRepository = sessionMessageRepository;
    }

    @Override
    public Session insert(Session session) {
        return sessionRepository.insert(session);
    }

    @Override
    public Optional<Session> findById(SessionId sessionId) {
        return sessionRepository.findById(sessionId);
    }

    @Override
    public Optional<Session> update(SessionId sessionId, UnaryOperator<Session> change) {
        return sessionRepository.update(sessionId, change);
    }

    @Override
    public List<TurnMessage> findMessages(SessionId sessionId) {
        return getHistory(sessionId).stream().map(StoredMessage::message).toList();
    }

    @Override
    public List<TurnMessage> findMessages(SessionId sessionId, TurnId turnId) {
        return getHistory(sessionId, turnId).stream().map(StoredMessage::message).toList();
    }

    @Override
    public List<StoredMessage> getHistory(SessionId sessionId, TurnId turnId) {
        return sessionMessageRepository.findByTurn(sessionId, turnId).stream()
                .sorted(Comparator.comparingLong(StoredMessage::sequence)).toList();
    }

    @Override
    public List<StoredMessage> getHistory(SessionId sessionId) {
        return sessionMessageRepository.findBySession(sessionId).stream()
                .sorted(Comparator.comparingLong(StoredMessage::sequence)).toList();
    }

    @Override
    public List<TurnMessage> append(SessionId sessionId, List<TurnMessage> added) {
        existing(sessionId);
        List<TurnMessage> identified = added.stream()
                .map(message -> message.id() == null ? message.stored(UUID.randomUUID().toString()) : message)
                .toList();
        return sessionMessageRepository.append(sessionId, identified).stream().map(StoredMessage::message).toList();
    }

    @Override
    public TurnMessage updateMessageMetadata(SessionId sessionId, String messageId,
                                             UnaryOperator<Map<String, Object>> change) {
        existing(sessionId);
        return sessionMessageRepository.update(sessionId, messageId,
                        message -> message.withMetadata(change.apply(message.metadata())))
                .map(StoredMessage::message)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Session " + sessionId.value() + " has no message " + messageId));
    }

    @Override
    public int deleteRange(SessionId sessionId, long from, long to) {
        existing(sessionId);
        return sessionMessageRepository.deleteRange(sessionId, from, to);
    }

    @Override
    public void deleteMessages(SessionId sessionId) {
        sessionMessageRepository.deleteBySession(sessionId);
    }

    @Override
    public SessionSteering getSteering(SessionId sessionId) {
        return sessionRepository.getSteering(sessionId);
    }

    @Override
    public SessionSteering updateSteering(SessionId sessionId, UnaryOperator<SessionSteering> change) {
        existing(sessionId);
        return sessionRepository.updateSteering(sessionId, change);
    }

    private void existing(SessionId sessionId) {
        sessionRepository.findById(sessionId).orElseThrow(() -> missing(sessionId));
    }

    private static NotFoundException missing(SessionId sessionId) {
        return new NotFoundException("There is no session " + sessionId.value());
    }
}
