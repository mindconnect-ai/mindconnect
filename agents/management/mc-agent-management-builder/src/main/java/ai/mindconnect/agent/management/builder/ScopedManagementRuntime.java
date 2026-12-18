package ai.mindconnect.agent.management.builder;

import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.OwnToolService;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.management.port.in.WorkingDirectoryBrowser;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * A {@link PluginManagementRuntime} acting for one fixed scope, as {@code in(scope)} hands it out: every
 * service is the local runtime's, wrapped so each call binds the scope for its length ({@link InScope}),
 * whichever thread calls; opening and listening run in the scope too, and the handles opened here act over
 * this view. It does not own the installation: closing it does nothing, the local runtime closes it all.
 */
final class ScopedManagementRuntime implements ManagementRuntime {

    private final PluginManagementRuntime local;
    private final ScopeSupplier scopeSupplier;
    private final Scope scope;

    ScopedManagementRuntime(PluginManagementRuntime local, ScopeSupplier scopeSupplier, Scope scope) {
        this.local = local;
        this.scopeSupplier = scopeSupplier;
        this.scope = scope;
    }

    /** The scope this view acts for, whichever thread asks. */
    @Override
    public Scope scope() {
        return scope;
    }

    @Override
    public SessionManagement sessionManagement() {
        return inScope(SessionManagement.class, local.sessionManagement());
    }

    @Override
    public TurnService turnService() {
        return inScope(TurnService.class, local.turnService());
    }

    @Override
    public AgentManagement agentManagement() {
        return inScope(AgentManagement.class, local.agentManagement());
    }

    @Override
    public AccessManagement accessManagement() {
        return inScope(AccessManagement.class, local.accessManagement());
    }

    @Override
    public AccessGuard accessGuard() {
        return inScope(AccessGuard.class, local.accessGuard());
    }

    @Override
    public WorkingDirectoryBrowser workingDirectoryBrowser() {
        return inScope(WorkingDirectoryBrowser.class, local.workingDirectoryBrowser());
    }

    @Override
    public SessionWorkspaceManagement sessionWorkspaceManagement() {
        return inScope(SessionWorkspaceManagement.class, local.sessionWorkspaceManagement());
    }

    @Override
    public OwnToolService ownToolService() {
        return inScope(OwnToolService.class, local.ownToolService());
    }

    @Override
    public UserToolService userToolService() {
        return inScope(UserToolService.class, local.userToolService());
    }

    @Override
    public NamespaceService namespaceService() {
        return inScope(NamespaceService.class, local.namespaceService());
    }

    @Override
    public UserService userService() {
        return inScope(UserService.class, local.userService());
    }

    /**
     * What the local runtime provides of {@code type}, wrapped to act in the scope.
     *
     * @throws IllegalArgumentException for a type that is not an interface: only an interface can be wrapped
     */
    @Override
    public <T> T get(Class<T> type) {
        requireInterface(type);
        return inScope(type, local.get(type));
    }

    /** As {@link #get}, if anything provides it. */
    @Override
    public <T> Optional<T> find(Class<T> type) {
        requireInterface(type);
        return local.find(type).map(found -> inScope(type, found));
    }

    @Override
    public ManagedSessionHandle openSession(SessionSpec sessionSpec) {
        return local.openSession(this, sessionSpec);
    }

    @Override
    public ManagedSessionHandle openSession(AgentId agentId) {
        return local.openSession(this, agentId);
    }

    @Override
    public Optional<ManagedSessionHandle> openExistingSession(SessionId sessionId) {
        return local.openExistingSession(this, sessionId);
    }

    @Override
    public Subscription listen(SessionListener listener) {
        return local.listen(scope, listener);
    }

    /** Does nothing: the view does not own the installation. */
    @Override
    public void close() {
    }

    private <T> T inScope(Class<T> type, T service) {
        return InScope.of(type, service, scopeSupplier, scope);
    }

    private static void requireInterface(Class<?> type) {
        if (!type.isInterface()) {
            throw new IllegalArgumentException("A runtime for one scope hands out interfaces only, which it can bind "
                    + "the scope around; " + type.getName() + " is a class");
        }
    }

    @Override
    public String toString() {
        return "ScopedManagementRuntime(" + scope + ")";
    }
}
