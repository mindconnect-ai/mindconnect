package ai.mindconnect.agent.session.port.out;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;

/**
 * Where the sessions themselves are kept — who it belongs to, its agent,
 * its metadata. Not its messages: those go to the message repository, and
 * the runtime's {@link SessionStore} is the two put together.
 *
 * <p>The steering messages waiting in a session are kept here, with the
 * session and not with its messages: they are not yet part of the
 * conversation, a round takes each exactly once, and they go when the
 * session goes — so they are read and changed as one step beside the
 * session's own record, not appended at a sequence.
 *
 * <p>A store of one's own writes seven methods; {@link #findByUser} and
 * {@link #findByParent} are read from {@link #findAll}, and a store that can
 * ask its database for them overrides them.
 */
public interface SessionRepository {

    /** @throws IllegalStateException if a session of that id exists already */
    Session insert(Session session);

    Optional<Session> findById(SessionId id);

    /**
     * Reads, changes and writes as one step: two callers that each change
     * something take turns instead of overwriting each other. Empty when
     * there is no such session.
     */
    Optional<Session> update(SessionId id, UnaryOperator<Session> change);

    /** A user's sessions that stand under no other, newest first. */
    default List<Session> findByUser(UserId user) {
        return findAll().stream()
                .filter(session -> user.equals(session.userId()) && session.parentId().isEmpty())
                .sorted(Comparator.comparing(Session::createdAt).reversed())
                .toList();
    }

    /** The sessions opened under this one — a sub-agent's, a fork taken as a child — oldest first. */
    default List<Session> findByParent(SessionId parent) {
        return findAll().stream()
                .filter(session -> session.parentId().filter(parent::equals).isPresent())
                .sorted(Comparator.comparing(Session::createdAt))
                .toList();
    }

    /** Every session of the namespace, those under others included, in any order: for moving them all. */
    List<Session> findAll();

    /** Removes the session and its steering messages, nothing else; whether there was one. */
    boolean deleteById(SessionId id);

    /** The session's waiting steering messages; none when nothing was ever kept for it. */
    SessionSteering getSteering(SessionId id);

    /**
     * Reads, changes and writes the session's steering messages as one step, starting from none
     * when nothing was kept yet, and returns them as they then stand.
     */
    SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change);
}
