package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's installation, as the runtime builder made it, with the registry its plugins
 * were installed in. The application asks the registry for what its plugins provide — stores, the
 * mapper, the models — beyond the management API; so the starter hands the builder a registry of its
 * own and exports both from here, once the runtime is started.
 */
public record ApplicationRuntime(ManagementRuntime managementRuntime, PluginRegistry registry) implements AutoCloseable {

    public SessionRuntime sessionRuntime() {
        return managementRuntime.sessionRuntime();
    }

    /** Closes the runtime, and with it the registry. */
    @Override
    public void close() {
        managementRuntime.close();
    }
}
