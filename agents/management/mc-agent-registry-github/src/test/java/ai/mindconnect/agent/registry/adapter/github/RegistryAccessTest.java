package ai.mindconnect.agent.registry.adapter.github;

import ai.mindconnect.agent.registry.domain.RegistryException;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A source reaches only the hosts and token variables the operator allows. */
class RegistryAccessTest {

    private final GitHubRegistryClient client = new GitHubRegistryClient(Duration.ZERO, Duration.ofSeconds(1),
            Map.of("ACME_TOKEN", "t1", "ANTHROPIC_API_KEY", "secret")::get,
            new RegistryAccess(Set.of(RegistryAccess.GITHUB_RAW_HOST), Set.of("ACME_TOKEN")),
            new JsonMapperFactory(List.of()));

    @Test
    void a_github_source_with_a_listed_token_variable_is_saved() {
        assertThatCode(() -> client.check(source(null, "ACME_TOKEN"), null)).doesNotThrowAnyException();
        assertThatCode(() -> client.check(source(null, null), null)).doesNotThrowAnyException();
    }

    @Test
    void a_token_variable_the_operator_did_not_list_is_refused_naming_the_setting() {
        assertThatThrownBy(() -> client.check(source(null, "ANTHROPIC_API_KEY"), null))
                .isInstanceOf(RegistryException.class)
                .hasMessageContaining("ANTHROPIC_API_KEY")
                .hasMessageContaining("mindconnect.registry.token-env-vars");
    }

    @Test
    void a_token_variable_the_stored_source_already_named_can_be_saved_again() {
        RegistrySource stored = source(null, "OLD_TOKEN");

        assertThatCode(() -> client.check(stored.withEnabled(false), stored)).doesNotThrowAnyException();
        assertThatThrownBy(() -> client.check(source(null, "OTHER_TOKEN"), stored))
                .isInstanceOf(RegistryException.class);
    }

    @Test
    void a_host_the_operator_did_not_list_is_refused_naming_the_setting() {
        assertThatThrownBy(() -> client.check(source("https://evil.example.com", null), null))
                .isInstanceOf(RegistryException.class)
                .hasMessageContaining("evil.example.com")
                .hasMessageContaining("mindconnect.registry.allowed-hosts");
    }

    @Test
    void plain_http_is_refused_even_for_an_allowed_host() {
        assertThatThrownBy(() -> client.check(source("http://raw.githubusercontent.com", null), null))
                .isInstanceOf(RegistryException.class);
    }

    @Test
    void a_listed_enterprise_host_is_allowed() {
        GitHubRegistryClient enterprise = new GitHubRegistryClient(Duration.ZERO, Duration.ofSeconds(1),
                name -> null, new RegistryAccess(Set.of("Raw.GitHub.Acme.Internal"), Set.of()),
                new JsonMapperFactory(List.of()));

        assertThatCode(() -> enterprise.check(source("https://raw.github.acme.internal/", null), null))
                .doesNotThrowAnyException();
    }

    @Test
    void a_redirect_to_another_host_or_to_http_is_refused() {
        URI current = URI.create("https://raw.githubusercontent.com/acme/registry/main/registry.json");

        assertThat(client.nextHop(current, "/acme/renamed/main/registry.json"))
                .isEqualTo(URI.create("https://raw.githubusercontent.com/acme/renamed/main/registry.json"));
        assertThatThrownBy(() -> client.nextHop(current, "https://169.254.169.254/latest/meta-data"))
                .isInstanceOf(RegistryException.class);
        assertThatThrownBy(() -> client.nextHop(current, "http://raw.githubusercontent.com/x"))
                .isInstanceOf(RegistryException.class);
    }

    @Test
    void a_stored_source_naming_an_unlisted_variable_still_reads_it() {
        assertThat(client.token(source(null, "ACME_TOKEN"))).isEqualTo("t1");
        assertThat(client.token(source(null, "ANTHROPIC_API_KEY"))).isEqualTo("secret");
    }

    @Test
    void the_lists_are_read_comma_separated() {
        assertThat(RegistryAccess.list(" A, ,B ,")).containsExactly("A", "B");
        assertThat(GitHubRegistryClientPlugin.ALLOWED_HOSTS.defaultValue())
                .containsExactly("raw.githubusercontent.com");
        assertThat(GitHubRegistryClientPlugin.TOKEN_ENV_VARS.defaultValue()).isEmpty();
    }

    private static RegistrySource source(String baseUrl, String tokenEnvVar) {
        RegistrySource parsed = RegistrySource.of("acme/registry");
        return new RegistrySource(parsed.id(), null, "acme", "registry", null, null, tokenEnvVar, baseUrl,
                true, null);
    }
}
