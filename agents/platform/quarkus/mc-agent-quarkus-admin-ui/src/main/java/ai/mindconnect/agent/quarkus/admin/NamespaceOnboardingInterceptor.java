package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOnboardingGuard;
import ai.mindconnect.agent.quarkus.security.DevUserInterceptor;
import ai.mindconnect.agent.quarkus.security.SignedInUser;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiCall;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiInterceptor;
import io.vertx.core.net.HostAndPort;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

/**
 * Brings a signed-in user into a namespace before anything else is decided for them: once per
 * session the onboarding is asked, and a user it finds no namespace for is turned away to the page
 * that says so, or with a {@code 403} where the caller is not a browser loading a page.
 */
@Singleton
@Priority(DevUserInterceptor.PRIORITY - 150)
public class NamespaceOnboardingInterceptor implements VertxUiInterceptor {

    private final NamespaceOnboardingGuard guard;

    NamespaceOnboardingInterceptor(AdminUi adminUi) {
        this.guard = new NamespaceOnboardingGuard(adminUi.namespaceOnboarding());
    }

    @Override
    public void intercept(RoutingContext context, VertxUiCall call) throws Exception {
        SignedInUser user = SignedInUser.of(context).orElse(null);
        if (user == null || NamespaceOnboardingGuard.isOpen(context.request().method().name(), context.normalizedPath())
                || context.session().get(NamespaceOnboardingGuard.ONBOARDED_SESSION_ATTRIBUTE) != null) {
            call.proceed();
            return;
        }
        HostAndPort authority = context.request().authority();
        if (guard.turnsAway(user.id(), authority == null ? null : authority.host())) {
            String accept = context.request().getHeader("Accept");
            if (accept != null && accept.contains("text/html")) {
                context.response().setStatusCode(303).putHeader("Location", NamespaceOnboardingGuard.NO_ACCESS).end();
            } else {
                context.response().setStatusCode(403).putHeader("Content-Type", "text/plain; charset=utf-8").end("No namespace");
            }
            return;
        }
        context.session().put(NamespaceOnboardingGuard.ONBOARDED_SESSION_ATTRIBUTE, Boolean.TRUE);
        call.proceed();
    }
}
