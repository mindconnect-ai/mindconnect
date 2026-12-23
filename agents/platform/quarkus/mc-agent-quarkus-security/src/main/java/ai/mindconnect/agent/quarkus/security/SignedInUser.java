package ai.mindconnect.agent.quarkus.security;

import ai.mindconnect.agent.UserId;
import io.vertx.ext.web.RoutingContext;

import java.util.Optional;

/**
 * Who a request is made by, as the host established it, kept on the request for everything that
 * runs after: the scope that is bound, the guards, the screens.
 *
 * @param displayName the name a screen greets the user by
 * @param email       the address the sign-in vouches for, or null
 */
public record SignedInUser(UserId id, String displayName, String email) {

    private static final String KEY = SignedInUser.class.getName();

    public static Optional<SignedInUser> of(RoutingContext context) {
        return Optional.ofNullable(context.get(KEY));
    }

    void signInto(RoutingContext context) {
        context.put(KEY, this);
    }
}
