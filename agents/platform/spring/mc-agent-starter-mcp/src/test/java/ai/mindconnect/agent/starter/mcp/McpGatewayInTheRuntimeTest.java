package ai.mindconnect.agent.starter.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.plugin.Plugin;

/**
 * The gateway and its administration are services of the runtime, so the MCP tools and the screens that ask the
 * runtime find them: the in-process ones, or the host's own gateway without an administration.
 */
class McpGatewayInTheRuntimeTest {

    @TempDir
    Path dataDirectory;

    @Test
    void the_in_process_gateway_and_its_administration_are_the_runtimes() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            LocalManagementRuntime runtime = context.getBean(LocalManagementRuntime.class);
            assertThat(runtime.find(McpGateway.class)).containsSame(context.getBean(McpGateway.class));
            assertThat(runtime.find(McpRegistryAdmin.class)).containsSame(context.getBean(McpRegistryAdmin.class));
        });
    }

    @Test
    void the_hosts_own_gateway_is_the_runtimes_and_there_is_no_administration() {
        runner().withUserConfiguration(McpGatewayAutoConfigurationTest.OwnGateway.class).run(context -> {
            assertThat(context).hasNotFailed();
            LocalManagementRuntime runtime = context.getBean(LocalManagementRuntime.class);
            assertThat(runtime.find(McpGateway.class)).containsInstanceOf(McpGatewayAutoConfigurationTest.StubGateway.class);
            assertThat(runtime.find(McpRegistryAdmin.class)).isEmpty();
        });
    }

    @Test
    void switched_off_the_runtime_has_neither() {
        runner().withPropertyValues("mindconnect.mcp.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            LocalManagementRuntime runtime = context.getBean(LocalManagementRuntime.class);
            assertThat(runtime.find(McpGateway.class)).isEmpty();
            assertThat(runtime.find(McpRegistryAdmin.class)).isEmpty();
        });
    }

    @Test
    void with_the_encryption_key_set_env_and_headers_are_stored_encrypted() {
        // A host of starters alone: no SecretCipher bean, only the property the runtime reads.
        runner().withPropertyValues("mindconnect.encryption.secret-key=0123456789abcdef").run(context -> {
            assertThat(context).hasNotFailed();
            McpServerRepository repository = context.getBean(McpServerRepository.class);
            repository.save(new McpServerRegistration(McpServerId.of("vault"), "vault", null, true, "vault",
                    new McpTarget.Process(List.of("vault-mcp"), Map.of("VAULT_TOKEN", "s3cr3t-env")), null));
            repository.save(new McpServerRegistration(McpServerId.of("remote"), "remote", null, true, "remote",
                    new McpTarget.Http(URI.create("https://mcp.example.com"),
                            Map.of("Authorization", "Bearer s3cr3t-header")), null));

            assertThat(storedRegistrations()).contains("VAULT_TOKEN", "Authorization")
                    .doesNotContain("s3cr3t-env", "s3cr3t-header");
        });
    }

    private String storedRegistrations() throws IOException {
        try (Stream<Path> files = Files.list(dataDirectory.resolve("test/system/mcp-servers"))) {
            return files.map(file -> {
                try {
                    return Files.readString(file);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }).collect(Collectors.joining("\n"));
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                // Listed in the wrong order on purpose: the services follow the gateway.
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class,
                        McpGatewayRuntimeServiceAutoConfiguration.class, McpGatewayAutoConfiguration.class))
                .withInitializer(context -> context.getBeanFactory()
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.namespace=test", "mindconnect.migrations.enabled=false",
                        // Naming one keeps the probe from shelling out to podman and docker.
                        "mindconnect.mcp.container-runtime=nothing-here")
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }
}
