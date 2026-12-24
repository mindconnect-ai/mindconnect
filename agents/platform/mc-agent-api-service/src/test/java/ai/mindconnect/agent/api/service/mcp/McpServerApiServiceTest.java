package ai.mindconnect.agent.api.service.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;
import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import ai.mindconnect.mcp.gateway.port.in.McpCatalog;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/**
 * MCP servers over the API: a secret of a target is answered masked and survives a change that sends the mask
 * back, and the tool name prefix of a registered server cannot be changed.
 */
class McpServerApiServiceTest {

    private static final McpTool SEARCH = new McpTool("search", "Searches.", Map.of("type", "object"));

    private final Map<McpServerId, McpServerRegistration> stored = new LinkedHashMap<>();
    private final List<McpServerRegistration> probed = new ArrayList<>();
    private final McpRegistryAdmin admin = new McpRegistryAdmin() {
        @Override
        public List<McpServerRegistration> all() {
            return List.copyOf(stored.values());
        }

        @Override
        public Optional<McpServerRegistration> findById(McpServerId id) {
            return Optional.ofNullable(stored.get(id));
        }

        @Override
        public void save(McpServerRegistration registration) {
            stored.put(registration.id(), registration);
        }

        @Override
        public void delete(McpServerId id) {
            stored.remove(id);
        }

        @Override
        public McpProbeResult probe(McpServerRegistration draft) {
            probed.add(draft);
            return McpProbeResult.success(List.of(SEARCH), 12);
        }

        @Override
        public McpDiscovery discovery(McpServerId id) {
            return new McpDiscovery(null, List.of(SEARCH));
        }

        @Override
        public void refresh(McpServerId id) {
        }
    };
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final McpServerApiService servers = new McpServerApiService(RegistryRuntime.over(registry));

    McpServerApiServiceTest() {
        registry.provide(McpRegistryAdmin.class, () -> admin);
    }

    private static McpServerView github(String token, String prefix) {
        return new McpServerView(null, "GitHub", null, null, prefix, new McpTargetView("http", null, null, null,
                null, null, "https://mcp.example.com/github", Map.of("Authorization", token)), null, null);
    }

    @Test
    void aSecretOfATargetIsAnsweredMaskedAndKeptWhenTheMaskComesBack() {
        McpServerView saved = servers.save("github", github("Bearer s3cret", "gh"));

        assertThat(saved.id()).isEqualTo("github");
        assertThat(saved.enabled()).isTrue();
        assertThat(saved.toolCount()).isNull();
        assertThat(saved.target().headers()).containsEntry("Authorization", McpTargetView.MASK);
        assertThat(servers.getServers()).extracting(McpServerView::id).containsExactly("github");

        servers.save("github", new McpServerView(null, "GitHub (work)", null, false, null, saved.target(), null, null));

        McpServerRegistration kept = stored.get(McpServerId.of("github"));
        assertThat(kept.displayName()).isEqualTo("GitHub (work)");
        assertThat(kept.enabled()).isFalse();
        assertThat(((McpTarget.Http) kept.target()).headers()).containsEntry("Authorization", "Bearer s3cret");
    }

    @Test
    void aMaskWithNothingStoredBehindItAndAMalformedTargetAreRefused() {
        assertThatThrownBy(() -> servers.save("github", github(McpTargetView.MASK, "gh")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("masked");
        assertThatThrownBy(() -> servers.save("github", new McpServerView(null, null, null, null, "gh", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("target");
        assertThatThrownBy(() -> servers.save("github", new McpServerView(null, null, null, null, "gh",
                new McpTargetView("ftp", null, null, null, null, null, null, null), null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("docker, process or http");
        assertThat(stored).isEmpty();
    }

    @Test
    void theToolNamePrefixIsFixedOnceAServerIsRegistered() {
        servers.save("github", github("Bearer s3cret", "gh"));

        assertThatThrownBy(() -> servers.save("github", github("Bearer s3cret", "git")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("stays 'gh'");
        assertThat(servers.save("github", github("Bearer other", "gh")).toolNamePrefix()).isEqualTo("gh");
    }

    @Test
    void aProbeConnectsWithTheStoredSecretAndStoresNothing() {
        servers.save("github", github("Bearer s3cret", "gh"));
        McpServerRegistration before = stored.get(McpServerId.of("github"));

        McpProbeView found = servers.probe("github", github(McpTargetView.MASK, null));

        assertThat(found.ok()).isTrue();
        assertThat(found.tools()).containsExactly(SEARCH);
        assertThat(found.durationMillis()).isEqualTo(12);
        assertThat(((McpTarget.Http) probed.get(0).target()).headers()).containsEntry("Authorization", "Bearer s3cret");
        assertThat(stored.get(McpServerId.of("github"))).isSameAs(before);
    }

    @Test
    void aStoredSecretIsNeitherProbedNorSavedToAnotherTarget() {
        servers.save("github", github("Bearer s3cret", "gh"));
        Map<String, String> masked = Map.of("Authorization", McpTargetView.MASK);
        McpServerView elsewhere = new McpServerView(null, null, null, null, null, new McpTargetView("http", null,
                null, null, null, null, "https://elsewhere.example/mcp", masked), null, null);
        McpServerView asProcess = new McpServerView(null, null, null, null, null, new McpTargetView("process", null,
                null, masked, null, List.of("env"), null, null), null, null);

        assertThatThrownBy(() -> servers.probe("github", elsewhere))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("masked");
        assertThatThrownBy(() -> servers.probe("github", asProcess))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("masked");
        assertThatThrownBy(() -> servers.save("github", elsewhere))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("masked");
        assertThat(probed).isEmpty();
    }

    @Test
    void aServerThereIsNoneOfIsNotFoundAndARegisteredOneListsItsToolsAndIsRemoved() {
        assertThatThrownBy(() -> servers.getServer("github")).isInstanceOf(RequestRefusedException.class);
        assertThatThrownBy(() -> servers.getTools("github")).isInstanceOf(RequestRefusedException.class);
        assertThatThrownBy(() -> servers.delete("github")).isInstanceOf(RequestRefusedException.class);

        servers.save("github", github("Bearer s3cret", "gh"));
        assertThat(servers.getTools("github").tools()).containsExactly(SEARCH);
        assertThat(servers.refreshTools("github").tools()).containsExactly(SEARCH);
        servers.delete("github");
        assertThat(servers.getServers()).isEmpty();
    }

    @Test
    void theCatalogAnswersItsEntriesAsTheyAreAndIsNotConfiguredWithoutOne() {
        assertThatThrownBy(() -> servers.searchCatalog("git")).isInstanceOf(NotConfiguredException.class);

        McpCatalogEntry entry = new McpCatalogEntry("github", "GitHub", "Repositories.", null, null,
                new McpTarget.Docker("mcp/github", null, Map.of("GITHUB_TOOLSETS", "repos"), null, null), List.of("github_search", "github_read"),
                List.of(new McpCatalogEntry.RequiredValue("GITHUB_TOKEN", "A token.", true)));
        registry.provide(McpCatalog.class, () -> new McpCatalog() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public List<McpCatalogEntry> search(String query, int limit) {
                return List.of(entry);
            }
        });

        List<McpCatalogEntryView> found = servers.searchCatalog("git");

        assertThat(found).extracting(McpCatalogEntryView::id).containsExactly("github");
        assertThat(found.get(0).target().image()).isEqualTo("mcp/github");
        assertThat(found.get(0).target().env()).containsEntry("GITHUB_TOOLSETS", "repos");
        assertThat(found.get(0).suggestedToolNamePrefix()).isEqualTo("github");
        assertThat(found.get(0).requiredEnv()).extracting(McpCatalogEntry.RequiredValue::envName)
                .containsExactly("GITHUB_TOKEN");
    }
}
