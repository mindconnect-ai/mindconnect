package ai.mindconnect.namespace.access.check;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.common.NotFoundException;

/**
 * The session management as whoever the current work runs for may use it — the user of the thread's scope,
 * or the system where the scope has none — every call asking the installation's {@link AccessGuard} first.
 * It is the only session management the registry hands out, so that every door — the management API, REST,
 * the UIs — asks the same questions. A session runs on an agent the current work may use, and on a model it
 * may use where the model is not the stored agent's own. A session it may not {@link AccessAction#READ read} is one that does
 * not exist — absent from every list, empty where a find answers, "There is no session" where a call needs
 * one — so nothing tells it is there; one it may read but not change or delete refuses with
 * {@link AccessDeniedException}. The access plugin decorates the registry's session management with it
 * ({@link AccessCheck}). Work that must see and change everything runs as the system, in a scope without a user.
 */
final class AccessCheckedSessionManagement implements SessionManagement {

    private final SessionManagement sessionManagement;
    private final Supplier<AgentRepository> agentRepository;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    /**
     * @param sessionManagement the sessions themselves, unchecked
     * @param agentRepository   the stored agents, where a stored agent is looked up for the check, whoever may
     *                          read it; asked for only then
     * @param guard             the installation's guard
     * @param scope             whose user the current work runs for
     */
    AccessCheckedSessionManagement(SessionManagement sessionManagement, Supplier<AgentRepository> agentRepository,
                                   AccessGuard guard, ScopeSupplier scope) {
        this.sessionManagement = sessionManagement;
        this.agentRepository = agentRepository;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public List<ManagedSession> getSessions(UserId user) {
        return readable(sessionManagement.getSessions(user));
    }

    @Override
    public List<ManagedSession> getSessions() {
        return readable(sessionManagement.getSessions());
    }

    /**
     * Opens the spec, on an agent the current work may {@link AccessAction#USE use} — the stored agent the
     * spec names ({@link ManagedSession#AGENT_ID}) too, whose own memory and stores the session reaches —
     * under a parent session it may write. A spec that names nobody or the program's
     * {@link SessionSpec#LOCAL_USER} is opened for the scope's user, where it has one; one for another user
     * only where the current work may write that user's sessions.
     */
    @Override
    public ManagedSession createSession(SessionSpec sessionSpec) {
        Scope current = scope.get();
        UserId user = current.user();
        SessionSpec spec = sessionSpec.onBehalfOf(user);
        if (!current.isSystem() && !Objects.equals(user, spec.userId())) {
            requireAccess(AccessAction.WRITE, AccessResource.Session.ofOwner(spec.userId()));
        }
        spec.parentId().ifPresent(parent -> require(parent, AccessAction.WRITE));
        requireUse(spec.agent(), spec.metadata().get(ManagedSession.AGENT_ID));
        return sessionManagement.createSession(spec);
    }

    @Override
    public ManagedSession fork(SessionId sessionId) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.fork(sessionId);
    }

    @Override
    public ManagedSession forkAsChild(SessionId sessionId) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.forkAsChild(sessionId);
    }

    @Override
    public List<ManagedSession> getChildSessions(SessionId sessionId) {
        return findSession(sessionId).isPresent() ? readable(sessionManagement.getChildSessions(sessionId)) : List.of();
    }

    @Override
    public Optional<ManagedSession> findSession(SessionId sessionId) {
        return sessionManagement.findSession(sessionId).filter(this::reads);
    }

    @Override
    public ManagedSession rename(SessionId sessionId, String title) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.rename(sessionId, title);
    }

    @Override
    public ManagedSession changeDirectories(SessionId sessionId, SessionDirectories directories) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.changeDirectories(sessionId, directories);
    }

    @Override
    public ManagedSession setMetadata(SessionId sessionId, String key, Object value) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.setMetadata(sessionId, key, value);
    }

    @Override
    public ManagedSession attachFile(SessionId sessionId, SessionAttachment file) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.attachFile(sessionId, file);
    }

    @Override
    public ManagedSession detachFile(SessionId sessionId, String fileName) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.detachFile(sessionId, fileName);
    }

    @Override
    public ManagedSession changeAgent(SessionId sessionId, AgentDefinition agent) {
        require(sessionId, AccessAction.WRITE);
        requireUse(agent, null);
        return sessionManagement.changeAgent(sessionId, agent);
    }

    /**
     * As for an agent's definition, for a stored agent; one that does not exist is the management's to refuse,
     * and one the current work may not {@link AccessAction#READ read} is refused as it is.
     *
     * @throws IllegalArgumentException for an agent the current work may not read, as for one that does not exist
     */
    @Override
    public ManagedSession useAgent(SessionId sessionId, AgentId agent) {
        require(sessionId, AccessAction.WRITE);
        agentRepository.get().findById(agent).ifPresent(found -> {
            if (!guard.allows(AccessAction.READ, AccessResource.Agent.of(found.definition().name()))) {
                throw new IllegalArgumentException("There is no agent " + agent.value());
            }
            requireUse(found.definition(), null);
        });
        return sessionManagement.useAgent(sessionId, agent);
    }

    @Override
    public Optional<AgentDefinition> findAgent(SessionId sessionId) {
        require(sessionId, AccessAction.READ);
        return sessionManagement.findAgent(sessionId);
    }

    /** Nothing happens for a session the current work may not read, as for one that does not exist. */
    @Override
    public void delete(SessionId sessionId) {
        Optional<ManagedSession> found = sessionManagement.findSession(sessionId);
        if (found.isPresent() && !reads(found.get())) {
            return;
        }
        found.ifPresent(session -> requireAccess(AccessAction.DELETE, resource(session)));
        sessionManagement.delete(sessionId);
    }

    @Override
    public List<ManagedMessage> getMessages(SessionId sessionId) {
        require(sessionId, AccessAction.READ);
        return sessionManagement.getMessages(sessionId);
    }

    @Override
    public int deleteMessagesInRange(SessionId sessionId, long from, long to) {
        require(sessionId, AccessAction.WRITE);
        return sessionManagement.deleteMessagesInRange(sessionId, from, to);
    }

    /** Hears {@code user}'s sessions where the current work may read them. */
    @Override
    public Subscription listen(UserId user, SessionLifecycleListener listener) {
        requireAccess(AccessAction.READ, AccessResource.Session.ofOwner(user));
        return sessionManagement.listen(user, listener);
    }

    /**
     * Lets the call on {@code sessionId} pass where the current work may do {@code action} with it, or where
     * there is no such session — the call itself answers that.
     *
     * @throws ai.mindconnect.common.NotFoundException for a session it may not read, as for one that does not exist
     * @throws AccessDeniedException    for one it may read but not do {@code action} with
     */
    private void require(SessionId sessionId, AccessAction action) {
        Optional<ManagedSession> found = sessionManagement.findSession(sessionId);
        if (found.isEmpty()) {
            return;
        }
        if (!reads(found.get())) {
            throw new NotFoundException("There is no session " + sessionId.value());
        }
        if (action != AccessAction.READ) {
            requireAccess(action, resource(found.get()));
        }
    }

    /**
     * Lets a session run on {@code agent} where the current work may {@link AccessAction#USE use} it, and the
     * stored agents it names as its own: by the id in its definition ({@link AgentDefinition#AGENT_ID}), whose
     * tools it binds, and by {@code storedId}, the session's {@link ManagedSession#AGENT_ID}. An id no stored
     * agent has names nothing to ask about. The definition's model is asked about too, unless the definition is a
     * stored agent's ({@link AgentSource#MANAGED}) and the stored agent of its name runs on that same model —
     * whoever may use an agent may use it on its own model; any other model, and any agent defined elsewhere
     * under a stored agent's name, is a choice of the user's. No agent, no question.
     *
     * @throws AccessDeniedException if the current work may not use one of them
     */
    private void requireUse(AgentDefinition agent, Object storedId) {
        agentNames(agent, storedId, agentRepository.get())
                .forEach(name -> requireAccess(AccessAction.USE, AccessResource.Agent.of(name)));
        String model = agent == null || agent.modelSettings() == null ? null : agent.modelSettings().model();
        if (model != null && !(agent.source() == AgentSource.MANAGED && ownModel(agent.name(), model))) {
            requireAccess(AccessAction.USE, AccessResource.LlmConfig.of(model));
        }
    }

    /**
     * The agents a session on {@code agent} runs as: its name, and the stored agents it names as its own by the id
     * in its definition ({@link AgentDefinition#AGENT_ID}) and by {@code storedId}. An id no stored agent has
     * names nothing.
     */
    static Set<String> agentNames(AgentDefinition agent, Object storedId, AgentRepository agentRepository) {
        Set<String> names = new LinkedHashSet<>();
        if (agent != null && agent.name() != null) {
            names.add(agent.name());
        }
        Stream.of(agent == null ? null : agent.metadata().get(AgentDefinition.AGENT_ID), storedId)
                .filter(id -> id instanceof String named && !named.isBlank())
                .forEach(id -> agentRepository.findById(AgentId.of((String) id))
                        .ifPresent(stored -> names.add(stored.definition().name())));
        return names;
    }

    /** Whether the stored agent named {@code name} runs on {@code model}. */
    private boolean ownModel(String name, String model) {
        return name != null && agentRepository.get().findByName(name)
                .map(stored -> stored.definition().modelSettings())
                .filter(settings -> model.equals(settings.model()))
                .isPresent();
    }

    private List<ManagedSession> readable(List<ManagedSession> sessions) {
        return sessions.stream().filter(this::reads).toList();
    }

    private boolean reads(ManagedSession session) {
        return guard.allows(AccessAction.READ, resource(session));
    }

    private void requireAccess(AccessAction action, AccessResource what) {
        guard.require(action, what);
    }

    private static AccessResource.Session resource(ManagedSession session) {
        return AccessResource.Session.of(session.id(), session.userId());
    }
}
