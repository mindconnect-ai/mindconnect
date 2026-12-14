package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.builder.RuntimeSessionHandle;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The {@link ManagedSessionHandle} a {@link PluginManagementRuntime} hands out. It is a
 * {@link RuntimeSessionHandle} for the session's turns, messages and listeners, on services that work in
 * the handle's scope ({@link InScope}), so whatever it does runs there, and is checked there; what is
 * done to the session as a managed one it does on the session and agent management, which ask the
 * access policy themselves.
 *
 * <p>The handle is handed out only to a scope that may read the session; what changes it — a turn, an
 * answer, a steer, a cancel, a withdrawn message, on the session or on a turn it handed out — asks the
 * access policy first ({@link #requireWrite}) and refuses with {@link AccessDeniedException} where the
 * scope may not write it, as an admin may not write another user's session unless the installation says
 * so. Reading and waiting pass.
 */
final class RuntimeManagedSessionHandle extends RuntimeSessionHandle implements ManagedSessionHandle {

    private final PluginManagementRuntime runtime;
    private final Scope scope;
    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    /** The session as the access policy is asked about it: its owner never changes. */
    private final AccessResource.Session resource;

    /** @param owner holds the handle once it listens: the runtime, as it holds its handles */
    RuntimeManagedSessionHandle(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope scope,
                                ManagedSession session, Owner owner) {
        super(InScope.of(SessionService.class, runtime.sessionService(), scopeSupplier, scope),
                InScope.of(TurnService.class, runtime.turnService(), scopeSupplier, scope), session.id(),
                spec -> runtime.handOut(scope,
                        runtime.callIn(scope, () -> runtime.sessionService().createSession(spec).id())),
                owner);
        this.runtime = runtime;
        this.scope = scope;
        this.resource = AccessResource.Session.of(session.id(), session.userId());
        this.sessionManagement = InScope.of(SessionManagement.class, runtime.sessionManagement(), scopeSupplier, scope);
        this.agentManagement = InScope.of(AgentManagement.class, runtime.agentManagement(), scopeSupplier, scope);
    }

    @Override
    public Scope scope() {
        return scope;
    }

    @Override
    public ManagedSessionHandle fork() {
        requireOpen();
        return runtime.handOut(scope, sessionManagement.fork(sessionId()).id());
    }

    @Override
    public ManagedSession getManagedSession() {
        return sessionManagement.findSession(sessionId()).orElseThrow(() ->
                new IllegalStateException("The session " + sessionId().value() + " no longer exists"));
    }

    @Override
    public ManagedSessionHandle forkAsChild() {
        requireOpen();
        return runtime.handOut(scope, sessionManagement.forkAsChild(sessionId()).id());
    }

    @Override
    public List<ManagedMessage> getManagedMessages() {
        requireOpen();
        return sessionManagement.getMessages(sessionId());
    }

    @Override
    public int deleteMessagesInRange(long from, long to) {
        requireOpen();
        return sessionManagement.deleteMessagesInRange(sessionId(), from, to);
    }

    @Override
    public WorkingMemory getWorkingMemory() {
        requireOpen();
        return runtime.callIn(scope, () -> runtime.get(MemoryInspection.class).inspect(sessionId()));
    }

    @Override
    public int compress() {
        requireWrite();
        return runtime.callIn(scope, () -> runtime.get(MemoryCompaction.class).compact(sessionId()));
    }

    @Override
    public ManagedSession changeDirectories(SessionDirectories directories) {
        requireOpen();
        runtime.find(WorkingDirPolicy.class).ifPresent(WorkingDirPolicy::requireChoice);
        return sessionManagement.changeDirectories(sessionId(), directories);
    }

    @Override
    public Optional<String> getOwnDirectory() {
        ManagedSession session = getManagedSession();
        return runtime.callIn(scope, () -> runtime.find(SessionDirectoryPolicy.class)
                .orElseGet(SessionDirectoryPolicy::unrestricted).ownDirectory(session));
    }

    @Override
    public ManagedSession rename(String title) {
        requireOpen();
        return sessionManagement.rename(sessionId(), title);
    }

    @Override
    public ManagedSession useAgent(String agentName) {
        requireOpen();
        AgentId agent = agentManagement.findAgentByName(agentName).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agentName)).id();
        return sessionManagement.useAgent(sessionId(), agent);
    }

    @Override
    public ManagedSession attachFile(SessionAttachment file) {
        requireOpen();
        return sessionManagement.attachFile(sessionId(), file);
    }

    @Override
    public ManagedSession detachFile(String fileName) {
        requireOpen();
        return sessionManagement.detachFile(sessionId(), fileName);
    }

    @Override
    public void delete() {
        requireOpen();
        sessionManagement.delete(sessionId());
        close();
    }

    /**
     * Lets a change of the session pass where the handle is open and its scope may write the session.
     *
     * @throws AccessDeniedException where it may not
     */
    @Override
    protected void requireWrite() {
        super.requireWrite();
        runtime.require(scope, AccessAction.WRITE, resource);
    }
}
