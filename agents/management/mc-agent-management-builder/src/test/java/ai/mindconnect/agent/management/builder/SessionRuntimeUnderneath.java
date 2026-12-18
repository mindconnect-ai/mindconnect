package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/**
 * The session runtime underneath a management runtime the builder made, for the tests that work on
 * the sessions and turns as such, in the calling thread's scope. The runtime does not hand it out.
 */
final class SessionRuntimeUnderneath {

    private SessionRuntimeUnderneath() {
    }

    static SessionRuntime of(ManagementRuntime runtime) {
        return ((PluginManagementRuntime) runtime).sessionRuntime();
    }
}
