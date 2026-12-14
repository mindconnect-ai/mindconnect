package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.credentials.service.ConnectionTools;
import ai.mindconnect.agent.admin.ui.rest.PendingAuthorization;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.adapter.memory.InMemoryOAuthProviderRepository;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.domain.OAuthProvider;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.oauth.OAuthFlow;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.schema.Schema;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Signing in again is only for the caller's own connection, checked on the way out and on the way back. */
class OAuthCallbackControllerTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final ConnectionSpec GOOGLE = ConnectionSpec.form("google", "Google account", Schema.object())
            .acquire(Acquisition.OAuth.of("google", "openid"));

    private final ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository(),
            Clock.systemUTC(), new ConnectionTools(() -> Optional.of(registry()), connection -> connection,
            Optional::empty));
    private final OAuthProviderRepository providers = new InMemoryOAuthProviderRepository();
    private final LocalManagementRuntime runtime = RegistryRuntime.over(pluginRegistry(service,
            new OAuthConnections(service, providers, new OAuthFlow(new ObjectMapper()))));
    private final OAuthCallbackController controller = new OAuthCallbackController(runtime);

    {
        providers.save(new OAuthProvider(UUID.randomUUID(), "google", "generic", "the-client-id", null,
                "https://login.example.com/authorize", "https://login.example.com/token", List.of(), true,
                Map.of(), Map.of()));
    }

    @Test
    void reconnecting_somebody_elses_connection_is_refused_before_the_provider_is_asked() {
        Connection alices = signedIn(ALICE);
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Void> answer = controller.authorize(BOB, "google", alices.id().value(), request);

        assertThat(message(answer)).isEqualTo("That connection is not there any more.");
        assertThat(request.getSession(false)).as("nothing was started").isNull();
    }

    @Test
    void a_callback_for_somebody_elses_connection_changes_nothing() {
        Connection alices = signedIn(ALICE);
        MockHttpServletRequest request = new MockHttpServletRequest();
        new PendingAuthorization("google", "google", "the-state", null, "https://mc.example.com/cb",
                Instant.now(), alices.id().value()).rememberOn(request);

        ResponseEntity<Void> answer = controller.callback(BOB, "the-code", "the-state", null, null, request);

        assertThat(message(answer)).isEqualTo("That connection is not there any more.");
        assertThat(service.find(ALICE, alices.id()).orElseThrow().value(Connection.ACCESS_TOKEN)).isEqualTo("at-1");
    }

    @Test
    void a_callback_without_this_sessions_state_is_refused_before_the_code_is_redeemed() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        new PendingAuthorization("google", "google", "the-state", null, "https://mc.example.com/cb",
                Instant.now(), null).rememberOn(request);

        ResponseEntity<Void> answer = controller.callback(BOB, "the-code", "another-state", null, null, request);

        assertThat(message(answer)).isEqualTo("That sign-in could not be matched to this browser. Start it again.");
        assertThat(service.getConnections(BOB, "google")).as("no connection was made from the code").isEmpty();
    }

    @Test
    void a_connection_id_that_is_no_id_at_all_is_refused_too() {
        ResponseEntity<Void> answer = controller.authorize(ALICE, "google", "../x", new MockHttpServletRequest());

        assertThat(message(answer)).isEqualTo("That connection is not there any more.");
    }

    @Test
    void every_answer_goes_back_to_the_connections_tab() {
        ResponseEntity<Void> answer = controller.authorize(ALICE, "nothing", null, new MockHttpServletRequest());

        assertThat(answer.getHeaders().getLocation()).hasToString(
                "/admin/profile?section=connections&connected=This+installation+cannot+sign+you+in+to+nothing.");
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private Connection signedIn(UserId user) {
        return service.attach(user, "google", "alice@example.com",
                new OAuth2UserCreds("at-1", "rt-1", Instant.now().plusSeconds(3600), List.of(), Map.of()),
                Map.of(OAuthConnections.PROVIDER_SETTING, "google"));
    }

    private static String message(ResponseEntity<Void> answer) {
        String location = answer.getHeaders().getLocation().toString();
        return URLDecoder.decode(location.substring(location.indexOf("connected=") + "connected=".length()),
                StandardCharsets.UTF_8);
    }

    private static ToolRegistry registry() {
        return new ToolRegistry() {
            @Override public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> scope) {
                return Optional.empty();
            }
            @Override public List<ConnectionSpec> connectionSpecs() { return List.of(GOOGLE); }
        };
    }

    private static PluginRegistry pluginRegistry(ConnectionService service, OAuthConnections oauth) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ConnectionService.class, () -> service);
        registry.provide(OAuthConnections.class, () -> oauth);
        registry.start();
        return registry;
    }
}
