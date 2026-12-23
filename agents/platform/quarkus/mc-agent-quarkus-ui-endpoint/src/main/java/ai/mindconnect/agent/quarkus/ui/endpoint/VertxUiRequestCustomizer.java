package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiRequest;
import io.vertx.ext.web.RoutingContext;

/** Adds what only the host knows to a request before an endpoint sees it: the user, the caller, a tenant. */
@FunctionalInterface
public interface VertxUiRequestCustomizer {

    void customize(RoutingContext context, UiRequest.Builder request);
}
