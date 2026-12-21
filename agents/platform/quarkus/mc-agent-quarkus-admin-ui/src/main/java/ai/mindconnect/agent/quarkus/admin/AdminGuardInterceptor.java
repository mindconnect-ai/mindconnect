package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespace.NamespaceAccessGuard;
import ai.mindconnect.agent.admin.ui.extension.ExtensionRouteGuard;
import ai.mindconnect.agent.admin.ui.profile.UserSetupNotices;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.quarkus.namespace.ScopeBindingInterceptor;
import ai.mindconnect.agent.quarkus.security.SignedInUser;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiCall;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiInterceptor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.port.in.ExtensionService;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

/**
 * Asks the admin UI's guards before a call reaches its screen, in the bound namespace: an
 * extension's route that is not installed here is not found, a screen the caller's role in the
 * namespace does not open is forbidden, and once per session the caller's setup notices are
 * brought up to date.
 */
@Singleton
@Priority(ScopeBindingInterceptor.PRIORITY - 100)
public class AdminGuardInterceptor implements VertxUiInterceptor {

    private final ExtensionRouteGuard extensionRouteGuard;
    private final NamespaceAccessGuard namespaceAccessGuard;
    private final UserSetupNotices setupNotices;

    AdminGuardInterceptor(LocalManagementRuntime runtime) {
        this.extensionRouteGuard = new ExtensionRouteGuard(runtime.get(ExtensionService.class));
        this.namespaceAccessGuard = new NamespaceAccessGuard(runtime.namespaceService(), runtime.get(ScopeSupplier.class),
                extensionRouteGuard::opensToUsers);
        this.setupNotices = new UserSetupNotices(runtime);
    }

    @Override
    public void intercept(RoutingContext context, VertxUiCall call) throws Exception {
        String path = context.normalizedPath();
        UserId user = SignedInUser.of(context).map(SignedInUser::id).orElse(null);
        String notFound = extensionRouteGuard.notFound(path).orElse(null);
        if (notFound != null) {
            refuse(context, 404, notFound);
            return;
        }
        String refusal = namespaceAccessGuard.refusal(context.request().method().name(), path, user).orElse(null);
        if (refusal != null) {
            refuse(context, 403, refusal);
            return;
        }
        if (user != null && context.session().get(UserSetupNotices.CHECKED_SESSION_ATTRIBUTE) == null) {
            context.session().put(UserSetupNotices.CHECKED_SESSION_ATTRIBUTE, Boolean.TRUE);
            setupNotices.update(user);
        }
        call.proceed();
    }

    private static void refuse(RoutingContext context, int status, String reason) {
        context.response().setStatusCode(status).putHeader("Content-Type", "text/plain; charset=utf-8").end(reason);
    }
}
