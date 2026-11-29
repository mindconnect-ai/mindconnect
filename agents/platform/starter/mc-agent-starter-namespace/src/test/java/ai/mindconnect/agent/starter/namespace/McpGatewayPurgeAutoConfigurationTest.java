package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.local.config.McpGatewayAutoConfiguration;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The gateway's purge is there exactly when the in-process gateway is. */
class McpGatewayPurgeAutoConfigurationTest {

    @TempDir
    Path dataDir;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                // Listed in the wrong order on purpose: the auto-configuration ordering must put the gateway first.
                .withConfiguration(AutoConfigurations.of(
                        McpGatewayPurgeAutoConfiguration.class, McpGatewayAutoConfiguration.class))
                .withBean(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()))
                // The gateway reads a Duration from @Value; a bare runner's conversion service does not know it.
                .withInitializer(context -> context.getBeanFactory()
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDir,
                        // Naming one keeps the probe from shelling out to podman and docker.
                        "mindconnect.mcp.container-runtime=nothing-here");
    }

    @Test
    void with_the_gateway_its_purge_is_there() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(NamespacePurge.class);
            assertThat(context).hasBean("mcpGatewayPurge");
        });
    }

    @Test
    void with_the_gateway_switched_off_there_is_no_purge() {
        runner().withPropertyValues("mindconnect.mcp.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(NamespacePurge.class);
        });
    }

    @Test
    void without_the_gateway_auto_configuration_there_is_no_purge() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(McpGatewayPurgeAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(NamespacePurge.class);
                });
    }
}
