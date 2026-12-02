package ai.mindconnect.agent.management;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.management.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionRepository;

/**
 * Session management on the session repository and the runtime's session
 * store, which keeps what was said. It reads and writes what the runtime reads and writes,
 * so a session renamed here is the session a turn finds. A session keeps the
 * definition of the stored agent it was opened on; the agent repository only
 * tells whether that agent changed since.
 */
public final class RepositorySessionManagement implements SessionManagement {


    private final SessionRepository sessionRepository;
    /** The runtime's store, for what was said in a session: the management reads it as a turn does. */
    private final SessionStore store;
    private final AgentRepository agentRepository;
    private final SessionDirectoryPolicy directoryPolicy;
    private final List<SessionCleanup> cleanups;
    private final SessionLifecycle lifecycle;
    private final ManagedSessionFork fork;
    private final AgentPin pin;

    /** @param lifecycle where a session's status is found and kept, and its users are told what changes */
    public RepositorySessionManagement(SessionRepository sessionRepository, SessionStore store,
                                       AgentRepository agentRepository, SessionDirectoryPolicy directoryPolicy,
                                       List<SessionCleanup> cleanups, SessionLifecycle lifecycle) {
        this.cleanups = List.copyOf(cleanups);
        this.lifecycle = lifecycle;
        this.sessionRepository = sessionRepository;
        this.store = store;
        this.agentRepository = agentRepository;
        this.directoryPolicy = directoryPolicy;
        this.fork = new ManagedSessionFork(sessionRepository, store, lifecycle);
        this.pin = new AgentPin(sessionRepository, agentRepository);
    }

    @Override
    public ManagedSession open(SessionSpec spec) {
        Map<String, Object> metadata = new LinkedHashMap<>(spec.metadata());
        metadata.remove(ManagedSession.AGENT);
        // The mark of what the session begins with: its stored agent as it is now, else its own definition.
        Optional<ManagedAgent> origin = metadata.get(ManagedSession.AGENT_ID) instanceof String id
                ? agentRepository.find(AgentId.of(id)) : Optional.empty();
        metadata.put(ManagedSession.AGENT_DIGEST,
                pin.digest(origin.map(ManagedAgent::definition).orElse(spec.agent())));
        return opened(spec, spec.agent(), metadata);
    }

    @Override
    public SessionSpec specOn(UserId user, AgentId agent) {
        AgentDefinition definition = agentRepository.find(agent).map(ManagedAgent::definition).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agent.value()));
        return SessionSpec.of(user, definition).withMetadata(ManagedSession.AGENT_ID, agent.value());
    }

    /** The session the spec describes, on this definition, its directories admitted by the policy. */
    private ManagedSession opened(SessionSpec spec, AgentDefinition definition, Map<String, Object> metadata) {
        UserId user = spec.userId();
        SessionId parent = spec.parentId().orElse(null);
        SessionId id = SessionId.of(UUID.randomUUID().toString());
        // Where the session above it works was admitted when that one was given it.
        Set<String> held = new HashSet<>();
        if (parent != null) {
            ManagedSession above = managed(existing(parent), agentRepository::find);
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
        sessionRepository.create(session);
        ManagedSession opened = managed(session, agentRepository::find);
        // A session opened under another one is its sub-agent's or its fork's: no list of the user's grows by it.
        if (parent == null) {
            lifecycle.tell(user, new SessionLifecycleEvent.Opened(id, opened.agentId().orElse(null), opened.type()));
        }
        return opened;
    }

    @Override
    public ManagedSession fork(SessionId sessionId) {
        Session source = pin.kept(existing(sessionId));
        return managed(fork.copyOf(source, source.parentId()), agentRepository::find);
    }

    @Override
    public ManagedSession forkAsChild(SessionId sessionId) {
        return managed(fork.copyOf(pin.kept(existing(sessionId)), Optional.of(sessionId)), agentRepository::find);
    }

    @Override
    public List<ManagedSession> list(UserId user) {
        return managed(sessionRepository.findByUser(user));
    }

    @Override
    public List<ManagedSession> children(SessionId sessionId) {
        return managed(sessionRepository.findByParent(sessionId));
    }

    @Override
    public Optional<ManagedSession> find(SessionId sessionId) {
        // One session is read as it is now, and what is kept of it put right: after a crash it may say otherwise.
        return sessionRepository.find(sessionId).map(pin::kept)
                .map(session -> managed(session, lifecycle.refresh(session), agentRepository::find));
    }

    @Override
    public ManagedSession rename(SessionId sessionId, String title) {
        ManagedSession renamed = changed(sessionId, session -> session.withMetadata(ManagedSession.TITLE, title));
        lifecycle.tell(renamed.userId(), new SessionLifecycleEvent.Renamed(sessionId, title));
        return renamed;
    }

    @Override
    public ManagedSession changeDirectories(SessionId sessionId, SessionDirectories directories) {
        ManagedSession current = managed(existing(sessionId), agentRepository::find);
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
        ManagedAgent stored = agentRepository.find(agent).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agent.value()));
        return changed(sessionId, session -> pin.pinned(session, stored));
    }

    @Override
    public Optional<AgentDefinition> agentOf(SessionId sessionId) {
        return Optional.ofNullable(pin.kept(existing(sessionId)).agent());
    }

    @Override
    public TurnId submit(TurnRequest request) {
        SessionId sessionId = request.sessionId();
        agentOf(sessionId).orElseThrow(() ->
                new IllegalStateException("Session " + sessionId.value() + " has no agent"));
        return lifecycle.submit(request);
    }


    @Override
    public void delete(SessionId sessionId) {
        sessionRepository.findByParent(sessionId).forEach(child -> delete(child.id()));
        sessionRepository.find(sessionId).ifPresent(session -> {
            store.deleteMessages(sessionId);
            sessionRepository.delete(sessionId);
            cleanups.forEach(cleanup -> cleanup.deleted(session));
            // As with opening: a session under another one was in no list of the user's.
            if (session.parentId().isEmpty()) {
                lifecycle.tell(session.userId(), new SessionLifecycleEvent.Deleted(sessionId));
            }
        });
    }

    @Override
    public List<ManagedMessage> messages(SessionId sessionId) {
        existing(sessionId);
        return store.history(sessionId).stream().map(ManagedMessage::of).toList();
    }

    @Override
    public int deleteFrom(SessionId sessionId, long sequence) {
        existing(sessionId);
        return store.deleteRange(sessionId, sequence, Long.MAX_VALUE);
    }

    @Override
    public int deleteRange(SessionId sessionId, long from, long to) {
        existing(sessionId);
        return store.deleteRange(sessionId, from, to);
    }

    private ManagedSession changed(SessionId sessionId, UnaryOperator<Session> change) {
        return sessionRepository.update(sessionId, change).map(session -> managed(session, agentRepository::find))
                .orElseThrow(() -> missing(sessionId));
    }

    private Session existing(SessionId sessionId) {
        return sessionRepository.find(sessionId).orElseThrow(() -> missing(sessionId));
    }

    private static IllegalArgumentException missing(SessionId sessionId) {
        return new IllegalArgumentException("There is no session " + sessionId.value());
    }

    /** The sessions of a list, each stored agent they came from read once. */
    private List<ManagedSession> managed(List<Session> sessions) {
        Map<AgentId, Optional<ManagedAgent>> read = new HashMap<>();
        return sessions.stream()
                .map(session -> managed(session, id -> read.computeIfAbsent(id, agentRepository::find)))
                .toList();
    }

    /**
     * The session with the status kept for it, where it is at the top of its tree: a list reads it
     * without asking every session's turns. One beneath another keeps none and is found anew.
     */
    private ManagedSession managed(Session session, Function<AgentId, Optional<ManagedAgent>> agents) {
        return managed(session, session.parentId().isEmpty()
                ? SessionLifecycle.storedStatus(session) : lifecycle.statusOf(session.id()), agents);
    }

    private ManagedSession managed(Session session, ManagedSession.Status status,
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
    public Subscription subscribe(UserId user, SessionLifecycleListener listener) {
        return lifecycle.subscribe(user, listener);
    }
}
