package ai.mindconnect.credentials.oauth;

import ai.mindconnect.credentials.adapter.memory.InMemoryOAuthProviderRepository;
import ai.mindconnect.credentials.domain.OAuthProvider;
import ai.mindconnect.credentials.port.out.OAuthProviderContribution;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** What a module brings with it, and what an operator's own decision does to it. */
class OAuthProviderContributionsTest {

    private final OAuthProviderRepository providers = new InMemoryOAuthProviderRepository();

    @Test
    void a_module_brings_its_registration_and_it_is_stored_once() {
        assertThat(install(contribution(null))).containsExactly("ms-graph");

        // A second start changes nothing — and must not, or an operator's edit
        // would be undone by every restart.
        assertThat(install(contribution(null))).isEmpty();
        assertThat(providers.findAll()).hasSize(1);
    }

    @Test
    void an_operators_own_client_id_replaces_the_shipped_one_and_nothing_else() {
        install(contribution("their-own-client-id"));

        OAuthProvider stored = providers.findByName("ms-graph").orElseThrow();
        assertThat(stored.clientId()).isEqualTo("their-own-client-id");
        assertThat(stored.authzUrl()).isEqualTo("https://login.example.com/authorize");
        assertThat(stored.defaultScopes()).containsExactly("offline_access");
        assertThat(stored.usePkce()).isTrue();
    }

    @Test
    void a_registration_the_operator_already_has_is_left_alone() {
        OAuthProvider theirs = new OAuthProvider(UUID.randomUUID(), "ms-graph", "microsoft",
                "their-client", "their-secret", "https://their.example.com/authorize",
                "https://their.example.com/token", List.of("Mail.Read"), false, Map.of(), Map.of());
        providers.save(theirs);

        assertThat(install(contribution(null))).isEmpty();
        assertThat(providers.findByName("ms-graph").orElseThrow()).isEqualTo(theirs);
    }

    @Test
    void an_operators_client_id_set_after_the_first_start_still_wins() {
        // The first start stored the shipped registration; the operator made
        // their own app afterwards and set the variable. Nobody re-installs.
        install(contribution(null));
        OAuthProvider shipped = providers.findByName("ms-graph").orElseThrow();

        assertThat(install(contribution("their-own-client-id"))).containsExactly("ms-graph");

        OAuthProvider stored = providers.findByName("ms-graph").orElseThrow();
        assertThat(stored.clientId()).isEqualTo("their-own-client-id");
        assertThat(stored.id()).isEqualTo(shipped.id());
        assertThat(stored.authzUrl()).isEqualTo(shipped.authzUrl());
        assertThat(stored.defaultScopes()).isEqualTo(shipped.defaultScopes());

        // And a start after that changes nothing again.
        assertThat(install(contribution("their-own-client-id"))).isEmpty();
    }

    @Test
    void a_changed_operator_client_id_replaces_the_previous_one() {
        install(contribution("first-app"));

        install(contribution("second-app"));

        assertThat(providers.findByName("ms-graph").orElseThrow().clientId()).isEqualTo("second-app");
        assertThat(providers.findAll()).hasSize(1);
    }

    @Test
    void the_operators_own_edits_survive_their_client_id_arriving() {
        install(contribution(null));
        OAuthProvider shipped = providers.findByName("ms-graph").orElseThrow();
        providers.save(new OAuthProvider(shipped.id(), shipped.name(), shipped.kind(), shipped.clientId(), null,
                shipped.authzUrl(), shipped.tokenUrl(), List.of("offline_access", "Mail.Read"), true,
                Map.of(), Map.of()));

        install(contribution("their-own-client-id"));

        OAuthProvider stored = providers.findByName("ms-graph").orElseThrow();
        assertThat(stored.clientId()).isEqualTo("their-own-client-id");
        assertThat(stored.defaultScopes()).containsExactly("offline_access", "Mail.Read");
    }

    @Test
    void a_shipped_client_secret_is_dropped_rather_than_stored() {
        // A registration that travels with a jar is a public client: whoever
        // has the jar has whatever it carries.
        OAuthProviderContribution careless = () -> new OAuthProvider(UUID.randomUUID(), "careless", "x",
                "client", "not-a-secret-any-more", "https://a/authorize", "https://a/token",
                List.of(), true, Map.of(), Map.of());

        install(careless);

        assertThat(providers.findByName("careless").orElseThrow().clientSecret()).isNull();
    }

    @Test
    void a_module_with_nothing_to_contribute_yet_is_quietly_skipped() {
        // Google has no shareable registration at all: its restricted scopes
        // make a shared app need an annual security assessment, while an
        // operator's own internal app needs none. So it waits for theirs.
        OAuthProviderContribution waiting = () -> null;

        assertThat(install(waiting)).isEmpty();
        assertThat(providers.findAll()).isEmpty();
    }

    @Test
    void an_operators_client_secret_is_stored_because_it_is_theirs_and_not_the_jars() {
        // The rule is about where a secret comes from, not whether there is one:
        // some providers have no public-client model for a server.
        OAuthProviderContribution theirs = new OAuthProviderContribution() {
            @Override public OAuthProvider provider() {
                return new OAuthProvider(UUID.randomUUID(), "google-oauth", "google", "shipped-id", null,
                        "https://accounts.example.com/authorize", "https://oauth.example.com/token",
                        List.of("scope"), true, Map.of(), Map.of());
            }
            @Override public String clientId() { return "their-id"; }
            @Override public String clientSecret() { return "their-secret"; }
        };

        install(theirs);

        OAuthProvider stored = providers.findByName("google-oauth").orElseThrow();
        assertThat(stored.clientId()).isEqualTo("their-id");
        assertThat(stored.clientSecret()).isEqualTo("their-secret");
    }

    @Test
    void one_broken_contribution_does_not_take_the_others_down() {
        OAuthProviderContribution broken = () -> {
            throw new IllegalStateException("no client id configured");
        };

        assertThat(install(broken, contribution(null))).containsExactly("ms-graph");
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private List<String> install(OAuthProviderContribution... contributions) {
        return new OAuthProviderContributions(providers, List.of(contributions)).install();
    }

    private static OAuthProviderContribution contribution(String operatorClientId) {
        return new OAuthProviderContribution() {
            @Override public OAuthProvider provider() {
                return new OAuthProvider(UUID.randomUUID(), "ms-graph", "microsoft", "shipped-client-id",
                        null, "https://login.example.com/authorize", "https://login.example.com/token",
                        List.of("offline_access"), true, Map.of(), Map.of());
            }
            @Override public String clientId() { return operatorClientId; }
        };
    }
}
