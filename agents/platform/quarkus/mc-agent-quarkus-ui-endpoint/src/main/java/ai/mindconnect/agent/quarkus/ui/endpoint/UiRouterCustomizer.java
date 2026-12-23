package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiRouter;

/** A bean that finishes the application's one {@link UiRouter} before it is mounted: adds endpoints, filters, error mappings. */
@FunctionalInterface
public interface UiRouterCustomizer {

    void customize(UiRouter router);
}
