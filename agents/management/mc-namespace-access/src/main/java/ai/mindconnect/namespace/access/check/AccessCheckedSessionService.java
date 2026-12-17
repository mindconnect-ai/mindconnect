package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * The runtime's sessions as whoever the current work runs for may reach them: reading, listing, listening and
 * counting need {@link AccessAction#READ}, giving a session another agent {@link AccessAction#WRITE}, and opening
 * one {@link AccessAction#WRITE} on the sessions of the user it is for where that is not the current user, on its
 * parent, and {@link AccessAction#READ} on the session it forks. Opening one and giving it another agent need
 * {@link AccessAction#USE} on the agent and on the stored agents it names as its own, as the session management
 * asks. A session the current work may not read does not
 * exist to it; one it may read but not change refuses with {@link AccessDeniedException}. The access plugin
 * decorates the registry's session service with it ({@link AccessCheck}).
 */
final class AccessCheckedSessionService implements SessionService {

    private final SessionService sessionService;
    private final SessionGuard sessionGuard;
    private final Supplier<AgentRepository> agentRepository;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    AccessCheckedSessionService(SessionService sessionService, SessionGuard sessionGuard,
                                Supplier<AgentRepository> agentRepository, AccessGuard guard, ScopeSupplier scope) {
        this.sessionService = sessionService;
        this.sessionGuard = sessionGuard;
        this.agentRepository = agentRepository;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public Session createSession(SessionSpec spec) {
        UserId user = scope.get().user();
        if (user == null || !user.equals(spec.userId())) {
            guard.require(AccessAction.WRITE, AccessResource.Session.ofOwner(spec.userId()));
        }
        spec.parentId().ifPresent(parent -> sessionGuard.require(parent, AccessAction.WRITE));
        spec.source().ifPresent(source -> sessionGuard.require(source, AccessAction.READ));
        requireUse(spec.agent(), spec.metadata().get(ManagedSession.AGENT_ID));
        return sessionService.createSession(spec);
    }

    @Override
    public Optional<Session> findSession(SessionId sessionId) {
        return sessionService.findSession(sessionId).filter(sessionGuard::reads);
    }

    @Override
    public List<TurnMessage> getMessages(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return sessionService.getMessages(sessionId);
    }

    @Override
    public List<Session> getSessions(UserId user) {
        return sessionService.getSessions(user).stream().filter(sessionGuard::reads).toList();
    }

    @Override
    public List<Session> getSubAgentSessions(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return sessionService.getSubAgentSessions(sessionId).stream().filter(sessionGuard::reads).toList();
    }

    @Override
    public Session changeAgent(SessionId sessionId, AgentDefinition agent) {
        sessionGuard.require(sessionId, AccessAction.WRITE);
        requireUse(agent, null);
        return sessionService.changeAgent(sessionId, agent);
    }

    private void requireUse(AgentDefinition agent, Object storedId) {
        AccessCheckedSessionManagement.agentNames(agent, storedId, agentRepository.get())
                .forEach(name -> guard.require(AccessAction.USE, AccessResource.Agent.of(name)));
    }

    @Override
    public Subscription listen(SessionId sessionId, SessionListener listener) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return sessionService.listen(sessionId, listener);
    }

    @Override
    public SessionUsage getUsage(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return sessionService.getUsage(sessionId);
    }

    @Override
    public SessionUsage getUsageWithChildSessions(SessionId sessionId) {
        sessionGuard.require(sessionId, AccessAction.READ);
        return sessionService.getUsageWithChildSessions(sessionId);
    }
}
