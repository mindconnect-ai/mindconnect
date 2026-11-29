package ai.mindconnect.agent.session.adapter.file;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSteering;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.filerepo.DocumentExistsException;
import ai.mindconnect.filerepo.Documents;
import ai.mindconnect.filerepo.FileRepo;

/**
 * Sessions under {@code {base}/{namespace}/sessions/{sessionId}/runtime-session.json}.
 * Not {@code session.json}: where the earlier runtime keeps its sessions in
 * the same data directory, that file in that folder is its own.
 * The path follows from the session id alone, which is what lets
 * {@link #update} lock exactly this session's file — reads take no lock,
 * and updates of one session take turns (see {@code mc-file-repo}).
 */
public final class FileSessionRepository implements SessionRepository {

    private static final String SESSIONS = "sessions";
    private static final String FILE_NAME = "runtime-session.json";
    private static final String STEERING_FILE_NAME = "steering.json";

    private final Documents<SessionId, Session> sessions;
    /** Beside the session's file, so a turn that takes its steering messages locks this file and not the session's. */
    private final Documents<SessionId, SessionSteering> steering;

    public FileSessionRepository(Path base, ObjectMapper json, ScopeSupplier scope) {
        this.sessions = Documents.of(Session.class)
                .path((SessionId id) -> SESSIONS + "/" + id.value() + "/" + FILE_NAME)
                // The partition of the namespace the current call works in.
                .build(() -> FileRepo.open(base, scope.namespace().value()), json);
        this.steering = Documents.of(SessionSteering.class)
                .path((SessionId id) -> SESSIONS + "/" + id.value() + "/" + STEERING_FILE_NAME)
                .build(() -> FileRepo.open(base, scope.namespace().value()), json);
    }

    @Override
    public Session create(Session session) {
        try {
            return sessions.create(session.id(), session);
        } catch (DocumentExistsException e) {
            throw new IllegalStateException("Session " + session.id().value() + " exists already", e);
        }
    }

    @Override
    public Optional<Session> find(SessionId id) {
        return sessions.find(id);
    }

    @Override
    public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
        return sessions.update(id, change);
    }

    @Override
    public List<Session> findByUser(UserId user) {
        return sessions.findAll(SESSIONS, FILE_NAME).stream()
                .filter(session -> session.userId().equals(user) && session.parentId() == null)
                .sorted(Comparator.comparing(Session::createdAt).reversed())
                .toList();
    }

    @Override
    public List<Session> findByParent(SessionId parent) {
        return sessions.findAll(SESSIONS, FILE_NAME).stream()
                .filter(session -> parent.equals(session.parentId()))
                .sorted(Comparator.comparing(Session::createdAt))
                .toList();
    }

    @Override
    public List<Session> findAll() {
        return sessions.findAll(SESSIONS, FILE_NAME).stream()
                .sorted(Comparator.comparing(Session::createdAt))
                .toList();
    }

    /** The session's file only: what else lies in its folder belongs to whoever put it there. */
    @Override
    public boolean delete(SessionId id) {
        // What waited for the session goes with it.
        steering.delete(id);
        return sessions.delete(id);
    }

    @Override
    public SessionSteering findSteering(SessionId id) {
        return steering.find(id).orElseGet(() -> SessionSteering.none(id));
    }

    @Override
    public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
        return steering.compute(id, kept -> change.apply(kept.orElseGet(() -> SessionSteering.none(id))));
    }
}
