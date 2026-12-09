package ai.mindconnect.agent.starter.session;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's installation, as the runtime builder made it, with the registry its plugins
 * were installed in. The application asks the registry for what its plugins provide — stores, the
 * mapper, the models — beyond the management API; so the starter hands the builder a registry of its
 * own and exports both from here, once the runtime is started.
 */
public record ApplicationRuntime(ManagementRuntime managementRuntime, PluginRegistry registry) implements AutoCloseable {

    /** The session runtime underneath the management runtime: sessions and turns in the calling thread's scope. */
    public SessionRuntime sessionRuntime() {
        return managementRuntime.get(SessionRuntime.class);
    }

    /** Closes the runtime, and with it the registry. */
    @Override
    public void close() {
        managementRuntime.close();
    }
}
