package ai.mindconnect.agent.session.adapter.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredSteering;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.filerepo.DocumentDirectory;
import ai.mindconnect.filerepo.FileRepo;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sessions under {@code {base}/{namespace}/sessions/{sessionId}/runtime-session.json}.
 * Not {@code session.json}: that name in the same folder is the earlier runtime's, which the
 * migration reads. The path follows from the session id alone, which is what lets
 * {@link #update} lock exactly this session's file. A list holds the sessions the current scope may
 * read; the others are left out as they are read.
 */
public final class FileSessionRepository implements SessionRepository {

    private static final String SESSIONS = "sessions";
    private static final String FILE_NAME = "runtime-session.json";
    private static final String STEERING_FILE_NAME = "steering.json";

    private final DocumentDirectory<SessionId, Session> sessionDirectory;
    /** Beside the session's file, so a turn that takes its steering messages locks this file and not the session's. */
    private final DocumentDirectory<SessionId, StoredSteering> steering;
    private final Path base;
    private final ScopeSupplier scope;
    private final AccessFilterSupplier access;

    public FileSessionRepository(Path base, ObjectMapper json, ScopeSupplier scope, AccessFilterSupplier access) {
        this.base = base;
        this.scope = scope;
        this.access = access;
        this.sessionDirectory = DocumentDirectory.of(Session.class)
                .path((SessionId id) -> SESSIONS + "/" + id.value() + "/" + FILE_NAME)
                // The partition of the namespace the current call works in.
                .build(() -> FileRepo.open(base, scope.namespace().value()), json);
        this.steering = DocumentDirectory.of(StoredSteering.class)
                .path((SessionId id) -> SESSIONS + "/" + id.value() + "/" + STEERING_FILE_NAME)
                .build(() -> FileRepo.open(base, scope.namespace().value()), json);
    }

    @Override
    public Session insert(Session session) {
        if (!sessionDirectory.insert(session.id(), session)) {
            throw new IllegalStateException("Session " + session.id().value() + " exists already");
        }
        return session;
    }

    @Override
    public Optional<Session> findById(SessionId id) {
        return sessionDirectory.findById(id);
    }

    @Override
    public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
        return sessionDirectory.update(id, change);
    }

    @Override
    public List<Session> findAll() {
        AccessFilter readable = access.filterFor(AccessAction.READ, AccessResource.Session.class);
        return sessionDirectory.findAll(SESSIONS, FILE_NAME).stream()
                .filter(session -> readable.matches(session.userId(), session.id().value()))
                .sorted(Comparator.comparing(Session::createdAt))
                .toList();
    }

    /**
     * The session's file only: what else lies in its folder belongs to whoever put it there. The
     * folder goes too once nothing is left in it.
     */
    @Override
    public boolean deleteById(SessionId id) {
        // What waited for the session goes with it.
        steering.deleteById(id);
        boolean deleted = sessionDirectory.deleteById(id);
        deleteFolderIfEmpty(FileRepo.open(base, scope.namespace().value()).resolve(SESSIONS + "/" + id.value()));
        return deleted;
    }

    private static void deleteFolderIfEmpty(Path folder) {
        try {
            Files.deleteIfExists(folder);
        } catch (DirectoryNotEmptyException kept) {
            // Somebody else's files are still in it; whoever deletes the last one takes the folder.
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public SessionSteering getSteering(SessionId id) {
        return steering.findById(id).map(StoredSteering::steering).orElseGet(() -> SessionSteering.none(id));
    }

    @Override
    public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
        return steering.compute(id, kept -> StoredSteering.of(change.apply(
                kept.map(StoredSteering::steering).orElseGet(() -> SessionSteering.none(id))))).steering();
    }
}
