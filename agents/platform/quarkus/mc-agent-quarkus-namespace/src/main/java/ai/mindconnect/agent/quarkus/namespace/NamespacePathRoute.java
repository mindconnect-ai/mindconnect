package ai.mindconnect.agent.quarkus.namespace;

import ai.mindconnect.agent.host.namespace.NamespacePathPrefix;
import ai.mindconnect.agent.scope.Namespace;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

import java.util.Optional;

/**
 * Lets a client name the namespace in the address: {@code /ns/{namespace}/admin/…} is
 * {@code /admin/…} in that namespace. The prefix is cut off before any other route sees the
 * request, which is routed again under its plain path; the namespace travels on with the request.
 */
@Singleton
public class NamespacePathRoute {

    private static final String NAMESPACE = NamespacePathRoute.class.getName() + ".namespace";
    /** Before every other route, the application's and Quarkus' own. */
    private static final int FIRST = -10_000;

    void mount(@Observes Router http) {
        http.route(NamespacePathPrefix.PREFIX + "/*").order(FIRST).handler(NamespacePathRoute::strip);
    }

    private static void strip(RoutingContext context) {
        NamespacePathPrefix prefix = NamespacePathPrefix.of(context.normalizedPath()).orElse(null);
        if (prefix == null) {
            context.next();
            return;
        }
        context.put(NAMESPACE, prefix.namespace());
        String query = context.request().query();
        context.reroute(query == null ? prefix.rest() : prefix.rest() + "?" + query);
    }

    static Optional<Namespace> namespaceOfPath(RoutingContext context) {
        return Optional.ofNullable(context.get(NAMESPACE));
    }
}
