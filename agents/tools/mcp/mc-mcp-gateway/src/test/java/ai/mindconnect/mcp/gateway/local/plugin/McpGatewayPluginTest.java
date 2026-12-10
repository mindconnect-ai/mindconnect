package ai.mindconnect.mcp.gateway.local.plugin;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerInfo;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.local.adapter.file.FileMcpStorePlugin;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class McpGatewayPluginTest {

    @TempDir
    Path data;

    @Test
    void a_server_saved_through_the_admin_is_one_the_gateway_offers() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.install(new McpGatewayPlugin());
            registry.start();

            registry.get(McpRegistryAdmin.class).save(registration("orders"));

            assertThat(registry.get(McpGateway.class).servers()).extracting(McpServerInfo::toolNamePrefix)
                    .containsExactly("orders");
        }
    }

    @Test
    void without_a_store_plugin_the_registrations_are_gone_with_the_registry() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.install(new McpGatewayPlugin());
            registry.start();
            registry.get(McpRegistryAdmin.class).save(registration("orders"));
        }
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.install(new McpGatewayPlugin());
            registry.start();
            assertThat(registry.get(McpRegistryAdmin.class).all()).isEmpty();
        }
    }

    @Test
    void on_files_a_registration_survives_a_new_registry_on_the_same_directory() {
        try (PluginRegistry registry = onFiles()) {
            registry.get(McpRegistryAdmin.class).save(registration("orders"));
        }
        // Where a server with the same data directory keeps it, too.
        assertThat(Files.exists(data.resolve("local/system/mcp-servers/orders.json"))).isTrue();

        try (PluginRegistry registry = onFiles()) {
            assertThat(registry.get(McpRegistryAdmin.class).findById(McpServerId.of("orders"))).isPresent();
            assertThat(registry.get(McpGateway.class).servers()).extracting(McpServerInfo::toolNamePrefix)
                    .containsExactly("orders");
        }
    }

    @Test
    void process_and_docker_targets_stay_off_until_the_program_allows_them() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.install(new McpGatewayPlugin());
            registry.start();
            assertThat(registry.setting(McpGatewayPlugin.ALLOW_PROCESS)).isFalse();
            assertThat(registry.setting(McpGatewayPlugin.ALLOW_DOCKER)).isFalse();
        }
    }

    private PluginRegistry onFiles() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, data);
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()));
        registry.install(new McpGatewayPlugin());
        registry.install(new FileMcpStorePlugin());
        registry.start();
        return registry;
    }

    private static McpServerRegistration registration(String id) {
        return new McpServerRegistration(McpServerId.of(id), id, null, true, id,
                new McpTarget.Http(URI.create("http://localhost:1/mcp"), Map.of()), null);
    }
}
