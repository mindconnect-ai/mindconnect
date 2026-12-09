package ai.mindconnect.agent.tools.virtualenv;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A host without Spring: the plugin and its settings, under the keys a Spring host reads. */
class VirtualEnvPluginTest {

    @Test
    void the_settings_keep_the_property_keys_and_defaults_of_the_spring_host() {
        assertThat(new VirtualEnvPlugin().settings()).extracting(setting -> setting.key()).containsExactly(
                "mindconnect.virtual-env.client.url",
                "mindconnect.virtual-env.client.default-template",
                "mindconnect.virtual-env.client.issuer",
                "mindconnect.virtual-env.client.audience",
                "mindconnect.virtual-env.client.token-lifetime",
                "mindconnect.virtual-env.client.token",
                "mindconnect.virtual-env.client.queue-timeout",
                "mindconnect.virtual-env.client.request-timeout",
                "mindconnect.virtual-env.client.idle-timeout");
        assertThat(VirtualEnvPlugin.DEFAULT_TEMPLATE.defaultValue()).isEqualTo("python");
        assertThat(VirtualEnvPlugin.AUDIENCE.defaultValue()).isEqualTo("mc-virtual-env");
        assertThat(VirtualEnvPlugin.TOKEN_LIFETIME.defaultValue()).isEqualTo(Duration.ofMinutes(5));
        assertThat(VirtualEnvPlugin.QUEUE_TIMEOUT.defaultValue()).isEqualTo(Duration.ofMinutes(10));
        assertThat(VirtualEnvPlugin.REQUEST_TIMEOUT.defaultValue()).isEqualTo(Duration.ofSeconds(60));
        assertThat(VirtualEnvPlugin.IDLE_TIMEOUT.defaultValue()).isEqualTo(Duration.ofHours(2));
    }

    @Test
    void without_a_server_the_tools_stay_on_this_machine() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new VirtualEnvPlugin());

        assertThat(registry.find(WorkspaceProvider.class)).isEmpty();
        assertThat(registry.find(OnBehalfTokens.class)).isEmpty();
    }

    @Test
    void with_a_server_and_an_issuer_the_tools_work_there_on_tokens_signed_per_call() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()));
        registry.set(VirtualEnvPlugin.URL, "http://localhost:9120");
        registry.set(VirtualEnvPlugin.ISSUER, "mindconnect-test");
        registry.install(new VirtualEnvPlugin());

        assertThat(registry.find(WorkspaceProvider.class)).containsInstanceOf(VirtualEnvWorkspaceProvider.class);
        assertThat(registry.find(OnBehalfTokens.class)).hasValueSatisfying(tokens ->
                assertThat(tokens.issuer()).isEqualTo("mindconnect-test"));
    }
}
