package ai.mindconnect.agent.quarkus.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.host.namespace.RequestScopeResolver;
import ai.mindconnect.agent.host.namespace.RequestScopeResolver.Resolution;
import ai.mindconnect.agent.host.runtime.HostSetting;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.quarkus.security.DevUserInterceptor;
import ai.mindconnect.agent.quarkus.security.SignedInUser;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiCall;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiInterceptor;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.namespace.port.in.HostNamespaceResolver;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.SettingSource;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Singleton;

/**
 * Binds the namespace {@link RequestScopeResolver} chooses for a call, with the caller, to the
 * thread until the call is answered. A namespace the caller may not work in is a {@code 403}, a
 * malformed one a {@code 400}.
 */
@Singleton
@Priority(ScopeBindingInterceptor.PRIORITY)
public class ScopeBindingInterceptor implements VertxUiInterceptor {

    /** Once the caller is known; whoever comes after works in the bound scope. */
    public static final int PRIORITY = DevUserInterceptor.PRIORITY - 200;

    private final ThreadBoundScopeSupplier scope;
    private final RequestScopeResolver resolver;

    ScopeBindingInterceptor(ThreadBoundScopeSupplier scope, LocalManagementRuntime runtime, SettingSource settingSource,
                            Instance<HostNamespaceResolver> hostNamespaceResolver) {
        this.scope = scope;
        // A request is somebody's only where the users are kept.
        boolean users = HostSetting.persistence(settingSource) != Persistence.MEMORY;
        this.resolver = new RequestScopeResolver(runtime.namespaceService(), users ? runtime.userService() : null,
                hostNamespaceResolver.isResolvable() ? hostNamespaceResolver.get() : HostNamespaceResolver.none());
    }

    @Override
    public void intercept(RoutingContext context, VertxUiCall call) throws Exception {
        UserId user = SignedInUser.of(context).map(SignedInUser::id).orElse(null);
        Resolution resolution = resolver.resolve(new VertxScopeRequest(context), user);
        if (resolution instanceof Resolution.Refused refused) {
            context.response().setStatusCode(refused.status())
                    .putHeader("Content-Type", "text/plain; charset=utf-8").end(refused.message());
            return;
        }
        var answered = ((Resolution.Resolved) resolution).scope();
        context.response().putHeader(RequestScopeResolver.HEADER, answered.namespace().value());
        scope.callIn(answered, () -> {
            call.proceed();
            return null;
        });
    }
}
