package ai.mindconnect.agent.quarkus.ui.endpoint;

import io.vertx.ext.web.RoutingContext;

/**
 * Stands around a call to a route, on the worker thread that answers it. It either lets the call
 * proceed, which is where something bound to the thread stays bound until the answer is written, or
 * answers the call itself and does not proceed.
 */
@FunctionalInterface
public interface VertxUiInterceptor {

    void intercept(RoutingContext context, VertxUiCall call) throws Exception;
}
