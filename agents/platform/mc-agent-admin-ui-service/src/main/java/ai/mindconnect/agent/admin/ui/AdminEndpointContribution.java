package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;

import java.util.List;

/**
 * Admin UI: a module's own @UiEndpoint screens, which the admin UI serves beside its own; none where the runtime
 * lacks what they show.
 */
@FunctionalInterface
public interface AdminEndpointContribution {

    List<Object> endpoints(LocalManagementRuntime runtime);
}
