package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.AdminRequest;
import ai.mindconnect.agent.quarkus.security.DevUserInterceptor;
import ai.mindconnect.agent.quarkus.security.SignedInUser;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiCall;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiInterceptor;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.HostAndPort;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import java.util.Optional;

/**
 * The request a screen is being rendered for, as the admin screens ask about it. A screen is plain
 * Java and is handed no request, so the call's context is kept for its thread while it is answered.
 */
@Singleton
@Priority(DevUserInterceptor.PRIORITY - 100)
public class CurrentRequest implements AdminRequest, VertxUiInterceptor {

    private final ThreadLocal<RoutingContext> current = new ThreadLocal<>();

    @Override
    public void intercept(RoutingContext context, VertxUiCall call) throws Exception {
        current.set(context);
        try {
            call.proceed();
        } finally {
            current.remove();
        }
    }

    @Override
    public String addressBarHostOrNull() {
        RoutingContext context = current.get();
        HostAndPort authority = context == null ? null : context.request().authority();
        return authority == null ? null : authority.host();
    }

    @Override
    public String baseUrl() {
        RoutingContext context = current.get();
        HttpServerRequest request = context == null ? null : context.request();
        if (request == null || request.authority() == null) return "https://<host>";
        return request.scheme() + "://" + request.authority();
    }

    @Override
    public Optional<UserId> signedInUser() {
        return signedIn().map(SignedInUser::id);
    }

    @Override
    public String signedInUserName() {
        return signedIn().map(SignedInUser::displayName).orElse("user");
    }

    private Optional<SignedInUser> signedIn() {
        return Optional.ofNullable(current.get()).flatMap(SignedInUser::of);
    }
}
