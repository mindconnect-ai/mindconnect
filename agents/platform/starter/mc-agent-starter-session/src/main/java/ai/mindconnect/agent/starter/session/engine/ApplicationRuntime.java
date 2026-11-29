package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's session runtime with the registry its plugins were installed in. The
 * application asks the registry for what its plugins provide — management, stores, the mapper —
 * which a program that only runs sessions never needs; so the starter hands the builder a registry
 * of its own and exports both from here, once the runtime is started.
 */
public record ApplicationRuntime(SessionRuntime sessionRuntime, PluginRegistry registry) implements AutoCloseable {

    /** Closes the runtime, and with it the registry. */
    @Override
    public void close() {
        sessionRuntime.close();
    }
}
