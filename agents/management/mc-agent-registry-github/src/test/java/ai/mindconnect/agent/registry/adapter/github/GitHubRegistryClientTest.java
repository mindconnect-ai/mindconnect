package ai.mindconnect.agent.registry.adapter.github;

import ai.mindconnect.agent.registry.domain.RegistryException;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * URL building, which is the whole of the client that can be tested without a
 * network — and the one part that must not be sloppy: the paths come out of
 * somebody else's index file.
 */
class GitHubRegistryClientTest {

    private final GitHubRegistryClient client =
            new GitHubRegistryClient(Duration.ZERO, Duration.ofSeconds(1), name -> null, new JsonMapperFactory(List.of()));

    private final RegistrySource source = RegistrySource.of("acme/registry@v1.0.0");

    @Test
    void builds_the_raw_url_of_a_repository_file() {
        assertThat(client.rawUrl(source, "agents/web-researcher.json"))
                .isEqualTo("https://raw.githubusercontent.com/acme/registry/v1.0.0/"
                        + "agents/web-researcher.json");
    }

    @Test
    void a_leading_slash_is_not_a_second_repository_root() {
        assertThat(client.rawUrl(source, "/registry.json"))
                .isEqualTo(client.rawUrl(source, "registry.json"));
    }

    @Test
    void refuses_a_path_that_climbs_out_of_the_repository() {
        assertThatThrownBy(() -> client.rawUrl(source, "../../etc/passwd"))
                .isInstanceOf(RegistryException.class);
        assertThatThrownBy(() -> client.rawUrl(source, "https://evil.example.com/x.json"))
                .isInstanceOf(RegistryException.class);
    }

    @Test
    void encodes_each_segment_but_keeps_the_separators() {
        assertThat(client.rawUrl(source, "agents/my agent.json"))
                .endsWith("/agents/my%20agent.json");
    }

    @Test
    void an_enterprise_host_replaces_the_raw_base_url() {
        RegistrySource enterprise = new RegistrySource(source.id(), null, "acme", "registry",
                "main", null, null, "https://raw.github.acme.internal/", true, null);

        assertThat(client.rawUrl(enterprise, "registry.json"))
                .isEqualTo("https://raw.github.acme.internal/acme/registry/main/registry.json");
    }

    @Test
    void a_file_read_with_a_token_is_not_served_from_the_cache_to_a_source_without_one() {
        java.util.List<String> fetchedWith = new java.util.ArrayList<>();
        GitHubRegistryClient caching = new GitHubRegistryClient(Duration.ofMinutes(10), Duration.ofSeconds(1),
                name -> "secret", new RegistryAccess(java.util.Set.of(RegistryAccess.GITHUB_RAW_HOST),
                java.util.Set.of("TEAM_TOKEN")), new JsonMapperFactory(List.of())) {
            @Override
            String get(RegistrySource from, String url) {
                fetchedWith.add(String.valueOf(from.tokenEnvVar()));
                return from.tokenEnvVar() == null ? "public" : "private";
            }
        };
        RegistrySource withToken = new RegistrySource(source.id(), null, "acme", "registry", "v1.0.0",
                null, "TEAM_TOKEN", null, true, null);
        RegistrySource withoutToken = new RegistrySource(source.id(), null, "acme", "registry", "v1.0.0",
                null, null, null, true, null);

        assertThat(caching.fetchText(withToken, "registry.json")).isEqualTo("private");
        assertThat(caching.fetchText(withToken, "registry.json")).isEqualTo("private");
        assertThat(caching.fetchText(withoutToken, "registry.json")).isEqualTo("public");
        assertThat(fetchedWith).containsExactly("TEAM_TOKEN", "null");
    }
}
