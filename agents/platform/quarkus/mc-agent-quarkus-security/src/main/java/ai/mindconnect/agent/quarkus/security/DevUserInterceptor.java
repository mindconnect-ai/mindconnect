package ai.mindconnect.agent.quarkus.security;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.host.runtime.SignInOffAccess;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiCall;
import ai.mindconnect.agent.quarkus.ui.endpoint.VertxUiInterceptor;
import ai.mindconnect.agent.security.UserRecorder;
import ai.mindconnect.plugin.setting.SettingSource;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import java.time.Clock;

/**
 * Sign-in off: every call runs as one fixed user, presented and recorded exactly like a signed-in
 * one, so nothing after it needs a second code path. It is the only way this host knows who calls,
 * so it refuses to start where the configuration asks for sign-in rather than serve everybody as
 * that user.
 */
@Singleton
@Priority(DevUserInterceptor.PRIORITY)
public class DevUserInterceptor implements VertxUiInterceptor {

    /** First of all: whoever comes after asks who the caller is. */
    public static final int PRIORITY = 1000;

    private final SignedInUser devUser;
    private final UserRecorder recorder;

    DevUserInterceptor(SettingSource settingSource, LocalManagementRuntime runtime) {
        if (SignInOffAccess.signInRequired(settingSource)) {
            throw new IllegalStateException("mindconnect." + SignInOffAccess.SIGN_IN + " is on, but the Quarkus host "
                    + "knows no sign-in yet: it serves every request as mindconnect." + SignInOffAccess.DEV_USER
                    + ". Turn sign-in off, or run the Spring host");
        }
        String name = SignInOffAccess.devUser(settingSource);
        this.devUser = new SignedInUser(UserId.of(name), name, null);
        this.recorder = new UserRecorder(runtime.userService(), Clock.systemUTC());
    }

    @Override
    public void intercept(RoutingContext context, VertxUiCall call) throws Exception {
        devUser.signInto(context);
        recorder.record(devUser.id(), devUser.id().value(), null, devUser.displayName(), null);
        Cookie timeZone = context.request().getCookie(UserRecorder.TIME_ZONE_COOKIE);
        recorder.offerTimeZone(devUser.id(), UserRecorder.timeZoneOfCookie(timeZone == null ? null : timeZone.getValue()));
        call.proceed();
    }
}
