package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.UserId;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * The caller of the current request, for controllers ({@code @CurrentUser})
 * and for services that act on the caller's behalf.
 *
 * <p>The host's {@link CurrentUserResolver} decides. A host without one gets
 * the fixed dev user ({@code mindconnect.auth.dev-user}) while authentication
 * is off — the behaviour of an installation without login — and nobody at all
 * once {@code mindconnect.auth.enabled=true}: switching authentication on
 * without a way to tell who is calling must close the API, not open it to a
 * default user.
 */
public class CurrentCaller {

    private final Supplier<Optional<CurrentUserResolver>> resolver;
    private final boolean authEnabled;
    private final UserId devUser;

    /**
     * @param authEnabled {@code mindconnect.auth.enabled}
     * @param devUser     {@code mindconnect.auth.dev-user}: who calls while authentication is off and no resolver says
     */
    public CurrentCaller(Supplier<Optional<CurrentUserResolver>> resolver, boolean authEnabled, String devUser) {
        this.resolver = resolver;
        this.authEnabled = authEnabled;
        this.devUser = UserId.of(devUser);
    }

    /** The authenticated caller; empty when there is none. */
    public Optional<UserId> current() {
        CurrentUserResolver host = resolver.get().orElse(null);
        if (host != null) {
            return host.currentUser();
        }
        return authEnabled ? Optional.empty() : Optional.of(devUser);
    }

    /**
     * The authenticated caller.
     *
     * @throws RequestRefusedException {@link RequestRefusedException.Reason#UNAUTHENTICATED} when there is none
     */
    public UserId require() {
        return current().orElseThrow(() -> new RequestRefusedException(RequestRefusedException.Reason.UNAUTHENTICATED,
                null));
    }
}
