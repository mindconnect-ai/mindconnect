package ai.mindconnect.agent.management.builder;

import java.util.function.Supplier;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * A {@link ManagementRuntime} on the started registry of a session runtime: the management API is
 * what the registry's plugins provide, the scope is the one the registry's stores ask, and closing the
 * session runtime closes the registry. A call runs in another scope only where the scope is bound per
 * thread; a runtime fixed to one scope runs a call in that one alone.
 */
final class PluginManagementRuntime implements ManagementRuntime {

    private final SessionRuntime sessionRuntime;
    private final PluginRegistry registry;
    private final ScopeSupplier scope;

    PluginManagementRuntime(SessionRuntime sessionRuntime, PluginRegistry registry, ScopeSupplier scope) {
        this.sessionRuntime = sessionRuntime;
        this.registry = registry;
        this.scope = scope;
    }

    @Override
    public SessionRuntime sessionRuntime() {
        return sessionRuntime;
    }

    @Override
    public AgentManagement agentManagement() {
        return registry.get(AgentManagement.class);
    }

    @Override
    public SessionManagement sessionManagement() {
        return registry.get(SessionManagement.class);
    }

    @Override
    public UserService userService() {
        return registry.get(UserService.class);
    }

    @Override
    public UserToolService userToolService() {
        return registry.get(UserToolService.class);
    }

    @Override
    public NamespaceService namespaceService() {
        return registry.get(NamespaceService.class);
    }

    @Override
    public void runIn(Scope scope, Runnable body) {
        runIn(scope, () -> {
            body.run();
            return null;
        });
    }

    @Override
    public <T> T runIn(Scope scope, Supplier<T> body) {
        if (this.scope instanceof ThreadBoundScopeSupplier bound) {
            return bound.runIn(scope, body);
        }
        if (!this.scope.get().equals(scope)) {
            throw new IllegalStateException("This runtime works in " + this.scope.get() + " alone, not in " + scope);
        }
        return body.get();
    }

    @Override
    public <T> T get(Class<T> type) {
        return registry.get(type);
    }

    @Override
    public void close() {
        sessionRuntime.close();
    }
}
