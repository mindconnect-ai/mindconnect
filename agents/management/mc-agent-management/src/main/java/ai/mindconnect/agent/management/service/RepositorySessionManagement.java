package ai.mindconnect.agent.management.service;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SystemSessionRepository;

/**
 * Session management on the session repository and the runtime's session
 * store, which keeps what was said. It reads and writes what the runtime reads and writes,
 * so a session renamed here is the session a turn finds. A session keeps the
 * definition of the stored agent it was opened on; the agent repository only
 * tells whether that agent changed since.
 */
public final class RepositorySessionManagement implements SessionManagement {


    private final SessionRepository sessionRepository;
    /** The same sessions as the system sees them: a session's children all go with it. */
    private final SessionRepository everySession;
    /** The runtime's store, for what was said in a session: the management reads it as a turn does. */
    private final SessionStore store;
    private final AgentRepository agentRepository;
    private final SessionDirectoryPolicy directoryPolicy;
    private final SessionLifecycle lifecycle;
    private final ManagedSessionFork fork;
    private final AgentPin pin;
    private final ScopeSupplier scope;

    /**
     * @param lifecycle where a session's status is read and kept, what is done to a session is said
     *                  and cleaned up after, and a user's listeners hear
     * @param scope     the scope of each call: a new session for nobody in particular is its user's, a list
     *                  holds what its user may read, a session's children are deleted as the system
     */
    public RepositorySessionManagement(SessionRepository sessionRepository, SessionStore store,
                                       AgentRepository agentRepository, SessionDirectoryPolicy directoryPolicy,
                                       SessionLifecycle lifecycle, ScopeSupplier scope) {
        this.lifecycle = lifecycle;
        this.sessionRepository = sessionRepository;
        this.everySession = SystemSessionRepository.of(sessionRepository, scope);
        this.store = store;
        this.agentRepository = agentRepository;
        this.directoryPolicy = directoryPolicy;
        this.fork = new ManagedSessionFork(sessionRepository, store, lifecycle);
        this.pin = new AgentPin(sessionRepository, agentRepository);
        this.scope = scope;
    }

    @Override
    public ManagedSession createSession(SessionSpec sessionSpec) {
        // A session opened for nobody in particular is the current user's.
        SessionSpec spec = sessionSpec.onBehalfOf(scope.get().user());
        Map<String, Object> metadata = new LinkedHashMap<>(spec.metadata());
        metadata.remove(ManagedSession.AGENT);
        // The mark of what the session begins with: its stored agent as it is now, else its own definition.
        Optional<ManagedAgent> origin = metadata.get(ManagedSession.AGENT_ID) instanceof String id
                ? agentRepository.findById(AgentId.of(id)) : Optional.empty();
        metadata.put(ManagedSession.AGENT_DIGEST,
                pin.digest(origin.map(ManagedAgent::definition).orElse(spec.agent())));
        return opened(spec, spec.agent(), metadata);
    }

    /** The session the spec describes, on this definition, its directories admitted by the policy. */
    private ManagedSession opened(SessionSpec spec, AgentDefinition definition, Map<String, Object> metadata) {
        UserId user = spec.userId();
        SessionId parent = spec.parentId().orElse(null);
        SessionId id = SessionId.of(UUID.randomUUID().toString());
        // Where the session above it works was admitted when that one was given it.
        Set<String> held = new HashSet<>();
        if (parent != null) {
            ManagedSession above = managed(existing(parent), agentRepository::findById);
            above.directories().additionalDirectories().forEach(directory -> held.add(directory.toString()));
            above.directories().workingDirectory().ifPresent(directory -> held.add(directory.toString()));
            directoryPolicy.ownDirectory(above).ifPresent(held::add);
        }
        metadata.putIfAbsent(ManagedSession.TYPE, ManagedSession.CHAT);
        String named = spec.metadata().get(Session.WORKING_DIRECTORY) instanceof String working ? working : null;
        Optional<String> working = named == null || named.isBlank()
                ? directoryPolicy.assign(user, id)
                : Optional.of(held.contains(named) ? named : directoryPolicy.admit(user, named));
        metadata.remove(Session.WORKING_DIRECTORY);
        working.ifPresent(directory -> metadata.put(Session.WORKING_DIRECTORY, directory));
        List<?> additional = spec.metadata().get(Session.ADDITIONAL_DIRECTORIES) instanceof List<?> listed
                ? listed : List.of();
        metadata.put(Session.ADDITIONAL_DIRECTORIES, additional.stream()
                .map(String::valueOf)
                .filter(directory -> !directory.isBlank())
                .map(directory -> held.contains(directory) ? directory : directoryPolicy.admit(user, directory))
                .distinct().toList());
        Session session = new Session(id, user, Optional.ofNullable(parent), definition, metadata, Instant.now());
        sessionRepository.insert(session);
        lifecycle.opened(session);
        return managed(session, agentRepository::findById);
    }

    @Override
    public ManagedSession fork(SessionId sessionId) {
        return managed(fork.open(SessionSpec.forkOf(pin.kept(existing(sessionId)))), agentRepository::findById);
    }

    @Override
    public ManagedSession forkAsChild(SessionId sessionId) {
        return managed(fork.open(SessionSpec.forkOf(pin.kept(existing(sessionId))).childOf(sessionId)),
                agentRepository::findById);
    }

    @Override
    public List<ManagedSession> getSessions(UserId user) {
        return managed(sessionRepository.findByUser(user));
    }

    @Override
    public List<ManagedSession> getSessions() {
        return managed(sessionRepository.findAll().stream()
                .filter(session -> session.parentId().isEmpty())
                .sorted(Comparator.comparing(Session::createdAt).reversed())
                .toList());
    }

    @Override
    public List<ManagedSession> getChildSessions(SessionId sessionId) {
        return managed(sessionRepository.findByParent(sessionId));
    }

    @Override
    public Optional<ManagedSession> findSession(SessionId sessionId) {
        // One session is read as it is now, and what is kept of it put right: after a crash it may say otherwise.
        return sessionRepository.findById(sessionId).map(pin::kept)
                .map(session -> managed(session, lifecycle.refresh(session), agentRepository::findById));
    }

    @Override
    public ManagedSession rename(SessionId sessionId, String title) {
        ManagedSession renamed = changed(sessionId, session -> session.withMetadata(ManagedSession.TITLE, title));
        lifecycle.renamed(sessionId, title);
        return renamed;
    }

    @Override
    public ManagedSession changeDirectories(SessionId sessionId, SessionDirectories directories) {
        ManagedSession current = managed(existing(sessionId), agentRepository::findById);
        Optional<String> own = directoryPolicy.ownDirectory(current);
        // What the session has passed once, or never had to: removing one directory resends the rest.
        Set<String> held = new HashSet<>();
        current.directories().additionalDirectories().forEach(directory -> held.add(directory.toString()));
        current.directories().workingDirectory().ifPresent(directory -> held.add(directory.toString()));
        own.ifPresent(held::add);

        String working = admitted(current, directories.workingDirectory().map(Path::toString).orElse(null), held);
        Set<String> additional = new LinkedHashSet<>();
        for (Path directory : directories.additionalDirectories()) {
            String admitted = admitted(current, directory.toString(), held);
            if (admitted != null) {
                additional.add(admitted);
            }
        }
        own.filter(directory -> !directory.equals(working)).ifPresent(additional::add);
        // Without the user's choice nothing changes but the directory the runtime gives the session itself.
        Set<String> after = new HashSet<>(additional);
        Optional.ofNullable(working).ifPresent(after::add);
        own.ifPresent(after::add);
        if (!after.equals(held) || !Objects.equals(working,
                current.directories().workingDirectory().map(Path::toString).orElse(null))) {
            directoryPolicy.requireChoice();
        }

        return changed(sessionId, session -> {
            Session moved = session.withMetadata(Session.ADDITIONAL_DIRECTORIES, List.copyOf(additional));
            // No working directory is no entry: an entry cannot hold nothing.
            return working == null ? moved.withoutMetadata(Session.WORKING_DIRECTORY)
                    : moved.withMetadata(Session.WORKING_DIRECTORY, working);
        });
    }

    /** The directory as it is stored: one the session has as it is, a new one as the policy admits it; none for blank. */
    private String admitted(ManagedSession session, String directory, Set<String> held) {
        if (directory == null || directory.isBlank()) {
            return null;
        }
        return held.contains(directory) ? directory : directoryPolicy.admit(session.userId(), directory);
    }

    @Override
    public ManagedSession attachFile(SessionId sessionId, SessionAttachment file) {
        return changed(sessionId, session -> {
            List<Object> attached = new ArrayList<>(without(session, file.name()));
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", file.id().orElse(null));
            entry.put("name", file.name());
            entry.put("mediaType", file.mediaType().orElse(null));
            entry.put("sizeBytes", file.sizeBytes());
            entry.put("path", file.path().orElse(null));
            entry.put("indexed", file.indexed());
            // An entry cannot hold nothing: a file without an id, a media type or a path has no such field.
            entry.values().removeIf(java.util.Objects::isNull);
            attached.add(entry);
            return session.withMetadata(ManagedSession.ATTACHMENTS, attached);
        });
    }

    @Override
    public ManagedSession detachFile(SessionId sessionId, String fileName) {
        return changed(sessionId, session ->
                session.withMetadata(ManagedSession.ATTACHMENTS, without(session, fileName)));
    }

    /** The session's attached files as they are stored, leaving out the one of that name. */
    private static List<?> without(Session session, String fileName) {
        return session.metadata().get(ManagedSession.ATTACHMENTS) instanceof List<?> attached
                ? attached.stream()
                        .filter(entry -> !(entry instanceof Map<?, ?> file && fileName.equals(file.get("name"))))
                        .toList()
                : List.of();
    }

    @Override
    public ManagedSession setMetadata(SessionId sessionId, String key, Object value) {
        return changed(sessionId, session -> session.withMetadata(key, value));
    }

    @Override
    public ManagedSession changeAgent(SessionId sessionId, AgentDefinition agent) {
        // The mark stays: it is what the copy is told apart from.
        return changed(sessionId, session -> pin.upToDate(session).orElse(session).withAgent(agent));
    }

    @Override
    public ManagedSession useAgent(SessionId sessionId, AgentId agent) {
        ManagedAgent stored = agentRepository.findById(agent).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agent.value()));
        return changed(sessionId, session -> pin.pinned(session, stored));
    }

    @Override
    public Optional<AgentDefinition> findAgent(SessionId sessionId) {
        return Optional.ofNullable(pin.kept(existing(sessionId)).agent());
    }

    @Override
    public void delete(SessionId sessionId) {
        sessionRepository.findById(sessionId).ifPresent(session -> {
            lifecycle.stop(session);
            remove(session);
        });
    }

    /** Deletes the session, in which nothing works any more, after those under it. */
    private void remove(Session session) {
        everySession.findByParent(session.id()).forEach(this::remove);
        lifecycle.deleting(session.id());
        store.deleteMessages(session.id());
        sessionRepository.deleteById(session.id());
        lifecycle.deleted(session);
    }

    @Override
    public List<ManagedMessage> getMessages(SessionId sessionId) {
        existing(sessionId);
        return store.getHistory(sessionId).stream().map(ManagedMessage::of).toList();
    }

    @Override
    public int deleteMessagesInRange(SessionId sessionId, long from, long to) {
        existing(sessionId);
        lifecycle.refuseDeleting(sessionId, store.getHistory(sessionId), from, to);
        return store.deleteRange(sessionId, from, to);
    }

    private ManagedSession changed(SessionId sessionId, UnaryOperator<Session> change) {
        return sessionRepository.update(sessionId, change).map(session -> managed(session, agentRepository::findById))
                .orElseThrow(() -> missing(sessionId));
    }

    private Session existing(SessionId sessionId) {
        return sessionRepository.findById(sessionId).orElseThrow(() -> missing(sessionId));
    }

    private static IllegalArgumentException missing(SessionId sessionId) {
        return new IllegalArgumentException("There is no session " + sessionId.value());
    }

    /** The sessions of a list, each stored agent they came from read once. */
    private List<ManagedSession> managed(List<Session> sessions) {
        Map<AgentId, Optional<ManagedAgent>> read = new HashMap<>();
        return sessions.stream()
                .map(session -> managed(session, id -> read.computeIfAbsent(id, agentRepository::findById)))
                .toList();
    }

    /**
     * The session with the status kept for it, where it is at the top of its tree: a list reads it
     * without asking every session's turns. One beneath another keeps none and is found anew.
     */
    private ManagedSession managed(Session session, Function<AgentId, Optional<ManagedAgent>> agents) {
        return managed(session, session.parentId().isEmpty()
                ? SessionLifecycle.storedStatus(session) : lifecycle.status(session.id()), agents);
    }

    private ManagedSession managed(Session session, SessionStatus status,
                                   Function<AgentId, Optional<ManagedAgent>> agents) {
        return new ManagedSession(
                session.id(),
                session.userId(),
                session.parentId(),
                pin.agentOf(session, agents),
                session.metadata().get(ManagedSession.TITLE) instanceof String title ? Optional.of(title)
                        : Optional.empty(),
                session.metadata().get(ManagedSession.TYPE) instanceof String type ? type : ManagedSession.CHAT,
                status,
                session.directories(),
                session.createdAt(),
                session.metadata());
    }

    @Override
    public Subscription listen(UserId user, SessionLifecycleListener listener) {
        return lifecycle.listen(user, listener);
    }
}
