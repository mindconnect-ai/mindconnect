package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.setup.PendingAuthorization;
import ai.mindconnect.agent.admin.setup.ToolConnectionService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.oauth.OAuthCallback;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.oauth.OAuthException;
import ai.mindconnect.credentials.oauth.OAuthFlow;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

/**
 * The two ends of signing in at a provider: away to it, and back.
 *
 * <p>Both are plain browser navigations rather than the API calls the rest of
 * this screen uses — a consent page cannot be fetched into a dialog, and the
 * provider redirects the browser, not a script.
 *
 * <p>What is trusted on the way back: the {@code state} this session
 * generated, and nothing else. A callback that does not echo it is somebody
 * else's — or somebody trying to attach their account to this user — and is
 * refused before the code is redeemed.
 */
@RestController
public class OAuthCallbackController {

    private static final Logger log = LoggerFactory.getLogger(OAuthCallbackController.class);

    /** Where the provider sends the browser back. Registered with the app, so it must not move. */
    public static final String CALLBACK = "/admin/oauth/callback";

    private static final String GONE = "That connection is not there any more.";

    private final ToolConnectionService toolConnectionService;
    private final ObjectProvider<OAuthConnections> oauth;
    private final Clock clock = Clock.systemUTC();

    public OAuthCallbackController(ToolConnectionService toolConnectionService, ObjectProvider<OAuthConnections> oauth) {
        this.toolConnectionService = Objects.requireNonNull(toolConnectionService, "toolConnectionService");
        this.oauth = Objects.requireNonNull(oauth, "oauth");
    }

    /**
     * Away to the provider.
     *
     * @param connection the id of one of the caller's signed-in connections to
     *                   sign in to again; null attaches a new one
     */
    @GetMapping("/admin/oauth/authorize/{provider}")
    public ResponseEntity<Void> authorize(@CurrentUser UserId user, @PathVariable("provider") String provider,
                                          @RequestParam(value = "connection", required = false) String connection,
                                          HttpServletRequest request) {
        OAuthConnections service = oauth.getIfAvailable();
        ConnectionSpec spec = toolConnectionService.spec(provider).orElse(null);
        Acquisition.OAuth acquisition = spec == null ? null : oauthAcquisition(spec).orElse(null);
        if (service == null || acquisition == null) {
            return back("This installation cannot sign you in to " + provider + ".");
        }
        if (connection != null && reconnectable(user, provider, connection).isEmpty()) {
            return back(GONE);
        }
        try {
            String redirectUri = callbackUri();
            OAuthFlow.Start start = service.begin(acquisition.providerName(), redirectUri, acquisition.scopes());
            new PendingAuthorization(acquisition.providerName(), provider, start.state(),
                    start.codeVerifier(), redirectUri, clock.instant(), connection).rememberOn(request);
            return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(start.authorizeUrl())).build();
        } catch (OAuthException e) {
            return back(e.getMessage());
        }
    }

    /** Every way this can go wrong ends on the profile with a sentence, not a blank error page. */
    @GetMapping(CALLBACK)
    public ResponseEntity<Void> callback(@CurrentUser UserId user,
                                         @RequestParam(value = "code", required = false) String code,
                                         @RequestParam(value = "state", required = false) String state,
                                         @RequestParam(value = "error", required = false) String error,
                                         @RequestParam(value = "error_description", required = false) String detail,
                                         HttpServletRequest request) {
        PendingAuthorization pending = PendingAuthorization.claim(request, state, clock.instant());
        if (error != null) {
            // The user said no, or the provider refused. Their words, not ours.
            return back(detail != null ? detail : "The provider refused: " + error);
        }
        if (pending == null) {
            return back("That sign-in could not be matched to this browser. Start it again.");
        }
        if (code == null || code.isBlank()) {
            return back("The provider sent no code back. Try connecting again.");
        }
        OAuthConnections service = oauth.getIfAvailable();
        if (service == null) {
            return back("This installation cannot store that connection.");
        }
        if (pending.connectionId() != null) {
            return reconnect(user, pending, code, service);
        }
        try {
            Connection created = service.complete(user,
                    OAuthCallback.of(pending.connectionProvider(), pending.providerName(), code)
                            .withLabel(label(pending))
                            .withCodeVerifier(pending.codeVerifier())
                            .withRedirectUri(pending.redirectUri()));
            // Tried out at once, and named after the account the test reports.
            ToolConnectionService.Arrival arrival = toolConnectionService.arrived(created);
            return back("\"" + arrival.connection().label() + "\" is connected."
                    + arrival.test().map(test -> " " + test.message()).orElse(""));
        } catch (OAuthException e) {
            log.info("Could not complete the {} sign-in: {}", pending.providerName(), e.getMessage());
            return back(e.getMessage());
        }
    }

    /**
     * The new credentials into the connection the sign-in was started for —
     * when it is still the caller's, and the same account signed in.
     */
    private ResponseEntity<Void> reconnect(UserId user, PendingAuthorization pending, String code,
                                           OAuthConnections service) {
        Connection stored = reconnectable(user, pending.connectionProvider(), pending.connectionId()).orElse(null);
        if (stored == null) {
            return back(GONE);
        }
        try {
            OAuth2UserCreds credentials = service.exchange(
                    OAuthCallback.of(pending.connectionProvider(), pending.providerName(), code)
                            .withCodeVerifier(pending.codeVerifier())
                            .withRedirectUri(pending.redirectUri()));
            ToolConnectionService.Reconnection result = toolConnectionService.reconnect(stored, credentials);
            if (!result.renewed()) {
                return back(refusal(stored, result));
            }
            return back("\"" + result.connection().label() + "\" is reconnected."
                    + result.test().map(test -> " " + test.message()).orElse(""));
        } catch (OAuthException e) {
            log.info("Could not complete the {} sign-in again: {}", pending.providerName(), e.getMessage());
            return back(e.getMessage());
        }
    }

    private static String refusal(Connection stored, ToolConnectionService.Reconnection result) {
        String recorded = stored.settings().get(OAuthConnections.ACCOUNT_SETTING);
        String nothingChanged = " Nothing was changed — use Connect to add it as a second account.";
        return result.test().flatMap(ConnectionTest::namedAccount)
                .map(account -> "You signed in as " + account + ", but this connection is " + recorded + "."
                        + nothingChanged)
                .orElseGet(() -> "Could not tell which account you signed in with"
                        + result.test().map(test -> " (" + test.message() + ")").orElse("")
                        + ", and this connection is " + recorded + ". Nothing was changed.");
    }

    /** One of the caller's own connections of that provider, made by signing in — nobody else's. */
    private Optional<Connection> reconnectable(UserId user, String provider, String id) {
        ConnectionId connectionId;
        try {
            connectionId = ConnectionId.of(id);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return toolConnectionService.service().flatMap(store -> store.find(user, connectionId))
                .filter(connection -> connection.provider().equals(provider))
                .filter(connection -> connection.credentials() instanceof OAuth2UserCreds);
    }

    /**
     * What the new connection is called until its test has named it; asking the
     * provider who the account belongs to is a different call per vendor.
     * Renaming is safe: the key is fixed when it is created.
     */
    private String label(PendingAuthorization pending) {
        return toolConnectionService.spec(pending.connectionProvider())
                .map(ConnectionSpec::title)
                .orElse(pending.connectionProvider());
    }

    private static Optional<Acquisition.OAuth> oauthAcquisition(ConnectionSpec spec) {
        return spec.acquisitions().stream()
                .filter(Acquisition.OAuth.class::isInstance).map(Acquisition.OAuth.class::cast)
                .findFirst();
    }

    /** The exact URI the provider was told and must be registered with the app. */
    private static String callbackUri() {
        return ServletUriComponentsBuilder.fromCurrentContextPath().path(CALLBACK).toUriString();
    }

    /** Back to the Connections tab, which shows {@code message} as a toast. */
    private static ResponseEntity<Void> back(String message) {
        String query = "?section=connections&connected=" + URLEncoder.encode(message, StandardCharsets.UTF_8);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(AdminLayout.PROFILE_URL + query)).build();
    }

}
