package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * The session management as the principal of a scope may use it, every call asking the installation's
 * access policy first. A session it may not {@link AccessAction#READ read} is one that does not exist —
 * absent from every list, empty where a find answers, "There is no session" where a call needs one — so
 * nothing tells it is there; one it may read but not change or delete refuses with
 * {@link AccessDeniedException}. The scope is asked at each call: a view that follows the thread's scope
 * checks the scope of the moment.
 */
final class AccessCheckedSessionManagement implements SessionManagement {

    private final SessionManagement sessionManagement;
    private final PluginManagementRuntime runtime;
    private final Supplier<Scope> scope;

    AccessCheckedSessionManagement(SessionManagement sessionManagement, PluginManagementRuntime runtime,
                                   Supplier<Scope> scope) {
        this.sessionManagement = sessionManagement;
        this.runtime = runtime;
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
     * Opens the spec, on an agent the principal may {@link AccessAction#USE use}; one for another user only
     * where the principal may write that user's sessions.
     */
    @Override
    public ManagedSession createSession(SessionSpec spec) {
        AccessPrincipal who = principal();
        if (!who.isSystem() && !who.is(spec.userId())) {
            runtime.access().require(who, AccessAction.WRITE, new AccessResource.Session(null, spec.userId()));
        }
        requireUse(runtime, who, spec.agent());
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
        AccessPrincipal who = principal();
        return sessionManagement.findSession(sessionId).filter(session -> reads(who, session));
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
        requireUse(runtime, principal(), agent);
        return sessionManagement.changeAgent(sessionId, agent);
    }

    @Override
    public ManagedSession useAgent(SessionId sessionId, AgentId agent) {
        require(sessionId, AccessAction.WRITE);
        requireUse(runtime, principal(), agent);
        return sessionManagement.useAgent(sessionId, agent);
    }

    @Override
    public Optional<AgentDefinition> findAgent(SessionId sessionId) {
        require(sessionId, AccessAction.READ);
        return sessionManagement.findAgent(sessionId);
    }

    /** Nothing happens for a session the principal may not read, as for one that does not exist. */
    @Override
    public void delete(SessionId sessionId) {
        AccessPrincipal who = principal();
        Optional<ManagedSession> found = sessionManagement.findSession(sessionId);
        if (found.isPresent() && !reads(who, found.get())) {
            return;
        }
        found.ifPresent(session -> runtime.access().require(who, AccessAction.DELETE, resource(session)));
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

    /** Hears {@code user}'s sessions where the principal may read them. */
    @Override
    public Subscription listen(UserId user, SessionLifecycleListener listener) {
        runtime.access().require(principal(), AccessAction.READ, AccessResource.Session.ofOwner(user));
        return sessionManagement.listen(user, listener);
    }

    /**
     * Lets the call on {@code sessionId} pass where the principal may do {@code action} with it, or where
     * there is no such session — the call itself answers that.
     *
     * @throws IllegalArgumentException for a session the principal may not read, as for one that does not exist
     * @throws AccessDeniedException    for one it may read but not do {@code action} with
     */
    private void require(SessionId sessionId, AccessAction action) {
        AccessPrincipal who = principal();
        Optional<ManagedSession> found = sessionManagement.findSession(sessionId);
        if (found.isEmpty()) {
            return;
        }
        if (!reads(who, found.get())) {
            throw new IllegalArgumentException("There is no session " + sessionId.value());
        }
        if (action != AccessAction.READ) {
            runtime.access().require(who, action, resource(found.get()));
        }
    }

    private List<ManagedSession> readable(List<ManagedSession> sessions) {
        AccessPrincipal who = principal();
        return sessions.stream().filter(session -> reads(who, session)).toList();
    }

    private boolean reads(AccessPrincipal who, ManagedSession session) {
        return runtime.access().allows(who, AccessAction.READ, resource(session));
    }

    private AccessPrincipal principal() {
        return runtime.principalOf(scope.get());
    }

    /** @throws AccessDeniedException if {@code who} may not run a session on {@code agent}; no agent, no question */
    static void requireUse(PluginManagementRuntime runtime, AccessPrincipal who, AgentDefinition agent) {
        if (agent != null && agent.name() != null) {
            runtime.access().require(who, AccessAction.USE, AccessResource.Agent.of(agent.name()));
        }
    }

    /** As for an agent's definition, for a stored agent; one that does not exist is the management's to refuse. */
    static void requireUse(PluginManagementRuntime runtime, AccessPrincipal who, AgentId agent) {
        Scope where = new Scope(who.namespace(), who.user(), Map.of());
        runtime.callIn(where, () -> runtime.agentManagement().findAgentById(agent))
                .ifPresent(found -> requireUse(runtime, who, found.definition()));
    }

    private static AccessResource.Session resource(ManagedSession session) {
        return AccessResource.Session.of(session.id(), session.userId());
    }
}
