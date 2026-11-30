package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link ManagementRuntime} on the started registry of a session runtime: the management API is
 * what the registry's plugins provide, and closing the session runtime closes the registry.
 */
final class PluginManagementRuntime implements ManagementRuntime {

    private final SessionRuntime sessionRuntime;
    private final PluginRegistry registry;
    private final UserEventHub userEvents;

    PluginManagementRuntime(SessionRuntime sessionRuntime, PluginRegistry registry, UserEventHub userEvents) {
        this.sessionRuntime = sessionRuntime;
        this.registry = registry;
        this.userEvents = userEvents;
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
    public Subscription subscribe(UserId user, SessionEventListener listener) {
        return userEvents.subscribe(user, listener);
    }

    @Override
    public void close() {
        sessionRuntime.close();
    }
}
