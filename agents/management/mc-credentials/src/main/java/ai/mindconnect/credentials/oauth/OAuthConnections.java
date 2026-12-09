package ai.mindconnect.credentials.oauth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.domain.OAuthProvider;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.credentials.port.in.ConnectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Attaching an account by signing in at the provider, rather than by typing a
 * password into a form.
 *
 * <p>The two halves of the round trip — {@link #begin} hands back where to
 * send the browser and the two values that have to survive until it comes
 * back; {@link #complete} turns the code into a stored connection. What is
 * remembered in between belongs to the browser session, not here: this object
 * is shared by every user of the installation.
 *
 * <p>{@link #ensureFresh} is the third half: a token that is about to run out
 * is renewed before a tool is handed it, so a call never fails on the clock.
 */
public class OAuthConnections {

    private static final Logger log = LoggerFactory.getLogger(OAuthConnections.class);

    /**
     * The setting that records which app registration a connection was made
     * through. Without it a refresh would not know whose token endpoint to
     * ask, and a user with two connections of one provider would be a guess.
     */
    public static final String PROVIDER_SETTING = "oauthProvider";

    /**
     * The setting that records whose account a connection signed in to, as
     * its test reported it. A second sign-in for the same connection must be
     * the same account, or the connection would silently change hands.
     */
    public static final String ACCOUNT_SETTING = "oauthAccount";

    private final ConnectionService connectionService;
    private final OAuthProviderRepository oauthProviderRepository;
    private final OAuthFlow flow;
    private final Clock clock;
    /** One lock per connection; a {@link ReentrantLock} because it is held across an HTTP call. */
    private final Map<ConnectionId, ReentrantLock> refreshLocks = new ConcurrentHashMap<>();

    public OAuthConnections(ConnectionService connectionService, OAuthProviderRepository oauthProviderRepository, OAuthFlow flow) {
        this(connectionService, oauthProviderRepository, flow, Clock.systemUTC());
    }

    public OAuthConnections(ConnectionService connectionService, OAuthProviderRepository oauthProviderRepository,
                            OAuthFlow flow, Clock clock) {
        this.connectionService = Objects.requireNonNull(connectionService, "connectionService");
        this.oauthProviderRepository = Objects.requireNonNull(oauthProviderRepository, "oauthProviderRepository");
        this.flow = Objects.requireNonNull(flow, "flow");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Whether this installation knows the app registration a spec asks for. */
    public Optional<OAuthProvider> provider(String providerName) {
        return oauthProviderRepository.findByName(providerName);
    }

    /**
     * Where to send the browser.
     *
     * @throws OAuthException when nothing is registered under that name — an
     *         installation that has the tools but not the app registration
     */
    public OAuthFlow.Start begin(String providerName, String redirectUri, List<String> scopes) {
        OAuthProvider provider = oauthProviderRepository.findByName(providerName).orElseThrow(() -> new OAuthException(
                "This installation has no app registration called \"" + providerName + "\", so it cannot "
                        + "sign you in there. An administrator registers one under OAuth providers."));
        return flow.start(provider, redirectUri, scopes);
    }

    /** The code from the callback, as a stored connection. */
    public Connection complete(UserId user, OAuthCallback callback) {
        String providerName = callback.providerName();
        OAuth2UserCreds credentials = exchange(callback);
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put(PROVIDER_SETTING, providerName);
        Connection created = connectionService.attach(user, callback.connectionProvider(), callback.label(),
                credentials, settings);
        log.info("Connected {} for {} through {}", callback.connectionProvider(), user.value(), providerName);
        return created;
    }

    /**
     * The code from the callback, as credentials and nothing stored yet — for
     * signing in again to a connection that exists, whose caller decides
     * whether they may replace the old ones.
     */
    public OAuth2UserCreds exchange(OAuthCallback callback) {
        String providerName = callback.providerName();
        OAuthProvider provider = oauthProviderRepository.findByName(providerName).orElseThrow(() ->
                new OAuthException("No app registration called \"" + providerName + "\" any more."));
        return flow.exchange(provider, callback.code(), callback.codeVerifier(), callback.redirectUri());
    }

    /**
     * The same connection with a token that will still be valid when it is
     * used. A connection that is not OAuth, or whose token has time left, is
     * handed back untouched.
     *
     * <p>One refresh per connection at a time. Two tool calls of one turn
     * often find the same token about to run out, and providers that rotate
     * refresh tokens take each one only once — the second call would be
     * refused and the connection marked expired, although nothing is wrong
     * with it. So the second waits for the first, reads the connection again
     * and uses the token the first one fetched.
     *
     * <p>A refusal is recorded on the connection rather than thrown: the tool
     * then says "connect it again" instead of failing the same way on every
     * call, and the list on the profile says so too.
     */
    public Connection ensureFresh(Connection connection) {
        if (!(connection.credentials() instanceof OAuth2UserCreds seen)
                || !OAuthFlow.needsRefresh(seen, clock.instant())) {
            return connection;
        }
        ReentrantLock lock = refreshLocks.computeIfAbsent(connection.id(), id -> new ReentrantLock());
        lock.lock();
        try {
            Connection current = connectionService.find(connection.userId(), connection.id()).orElse(connection);
            if (!(current.credentials() instanceof OAuth2UserCreds credentials)) {
                return current;
            }
            if (!OAuthFlow.needsRefresh(credentials, clock.instant())) {
                // Somebody else refreshed it while this call was waiting.
                return current;
            }
            String providerName = current.settings().get(PROVIDER_SETTING);
            OAuthProvider provider = providerName == null ? null : oauthProviderRepository.findByName(providerName).orElse(null);
            if (provider == null) {
                return unusable(current, "the app registration it was made with is gone");
            }
            try {
                return connectionService.replaceCredentials(current.id(), flow.refresh(provider, credentials));
            } catch (OAuthException e) {
                log.info("Could not refresh {} of {}: {}", current.key(), current.userId().value(),
                        e.getMessage());
                return unusable(current, e.getMessage());
            }
        } finally {
            lock.unlock();
        }
    }

    private Connection unusable(Connection connection, String reason) {
        connectionService.markUnusable(connection.id(),
                ai.mindconnect.credentials.domain.ConnectionState.EXPIRED, reason);
        return connection.withState(ai.mindconnect.credentials.domain.ConnectionState.EXPIRED,
                reason).withUpdatedAt(clock.instant());
    }
}
