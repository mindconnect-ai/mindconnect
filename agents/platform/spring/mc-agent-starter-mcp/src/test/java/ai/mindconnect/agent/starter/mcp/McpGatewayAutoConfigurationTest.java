package ai.mindconnect.agent.starter.mcp;

import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpDiscoveryStore;
import ai.mindconnect.mcp.gateway.port.out.McpStoreFactory;
import ai.mindconnect.mcp.gateway.service.LocalMcpGateway;
import ai.mindconnect.mcp.gateway.adapter.file.FileMcpServerRepository;

import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.adapter.encryption.EncryptingMcpServerRepository;
import ai.mindconnect.mcp.gateway.domain.McpCaller;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.domain.McpResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerInfo;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What this module contributes is conditional, and a condition is only
 * provable by starting a context.
 */
class McpGatewayAutoConfigurationTest {

    @TempDir
    Path dataDir;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(McpGatewayAutoConfiguration.class))
                .withBean(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()))
                // A bare runner converts with Spring's default service, which
                // does not know Duration; a real Boot application uses this
                // one. Without it the test would fail on
                // @Value("${…ttl:PT6H}") for a reason the product does not
                // have. It goes on the bean factory, because that is what
                // converts @Value on a bean method's parameters.
                .withInitializer(context -> context.getBeanFactory()
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDir,
                        // Naming one keeps the probe from shelling out to
                        // podman and docker in a unit test.
                        "mindconnect.mcp.container-runtime=nothing-here");
    }

    @Test
    void by_default_the_local_gateway_and_its_admin_are_there() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(McpGateway.class);
            assertThat(context).hasSingleBean(McpRegistryAdmin.class);
            // One gateway the application sees, for every namespace: the local one.
            assertThat(context.getBean(McpGateway.class)).isInstanceOf(LocalMcpGateway.class);
        });
    }

    /** With the runtime and its encryption key: the key is the runtime's, not a bean of the host. */
    private ApplicationContextRunner withEncryptionKey() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, McpGatewayAutoConfiguration.class))
                .withInitializer(context -> context.getBeanFactory()
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDir, "mindconnect.persistence=memory",
                        "mindconnect.migrations.enabled=false", "mindconnect.mcp.container-runtime=nothing-here",
                        "mindconnect.encryption.secret-key=0123456789abcdef")
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }

    @Test
    void with_an_encryption_key_the_values_of_a_registration_are_stored_encrypted() {
        withEncryptionKey().run(context -> {
            McpServerRepository repository = context.getBean(McpServerRepository.class);
            assertThat(repository).isInstanceOf(EncryptingMcpServerRepository.class);
            repository.save(new McpServerRegistration(McpServerId.of("vault"), "vault", null, true, "vault",
                    new McpTarget.Process(List.of("vault-mcp"), Map.of("VAULT_TOKEN", "s3cr3t")), null));

            assertThat(vaultFile()).contains("VAULT_TOKEN").doesNotContain("s3cr3t");
        });
    }

    @Test
    void values_stored_in_plain_are_stored_encrypted_once_a_key_is_there() throws IOException {
        McpServerRegistration vault = new McpServerRegistration(McpServerId.of("vault"), "vault", null, true,
                "vault", new McpTarget.Process(List.of("vault-mcp"), Map.of("VAULT_TOKEN", "s3cr3t")), null);
        runner().run(context -> context.getBean(McpServerRepository.class).save(vault));
        assertThat(vaultFile()).contains("s3cr3t");

        withEncryptionKey().run(context -> {
            assertThat(vaultFile()).contains("VAULT_TOKEN").doesNotContain("s3cr3t");
            McpTarget.Process read = (McpTarget.Process) context.getBean(McpServerRepository.class)
                    .findById(McpServerId.of("vault")).orElseThrow().target();
            assertThat(read.env()).containsEntry("VAULT_TOKEN", "s3cr3t");
        });
    }

    private String vaultFile() throws IOException {
        try (Stream<Path> files = Files.list(dataDir.resolve("local/system/mcp-servers"))) {
            return Files.readString(files.filter(file -> file.getFileName().toString().startsWith("vault"))
                    .findFirst().orElseThrow());
        }
    }

    @Test
    void by_default_registrations_are_files() {
        runner().run(context -> {
            assertThat(context.getBean(McpServerRepository.class)).isInstanceOf(FileMcpServerRepository.class);
        });
    }

    @Test
    void a_store_factory_bean_takes_the_place_of_the_files() {
        // How the Postgres starter puts registrations and discovery cache into tables.
        runner().withUserConfiguration(OwnStores.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(McpServerRepository.class)).isSameAs(OwnStores.REPOSITORY);
            // The bundled registrations went into that store, not into a directory.
            assertThat(dataDir.resolve("local")).doesNotExist();
        });
    }

    @Test
    void postgres_without_a_store_factory_keeps_the_files() {
        // mc-mcp-gateway-pg not on the classpath: the servers stay where they are rather than vanish.
        runner().withPropertyValues("mindconnect.persistence=postgres").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(McpServerRepository.class)).isInstanceOf(FileMcpServerRepository.class);
        });
    }

    @Test
    void a_host_with_its_own_gateway_gets_a_context_that_starts() {
        // The point of this test: it did not. The admin bean returned null,
        // Spring filed a NullBean whose declared type still satisfied the
        // screen's @ConditionalOnBean, and the screen's required constructor
        // argument could then not be resolved — so replacing the gateway,
        // which this module exists to allow, brought the application down at
        // startup instead of quietly doing without the admin screen.
        runner().withUserConfiguration(OwnGateway.class).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(McpGateway.class);
            assertThat(context.getBean(McpGateway.class)).isInstanceOf(StubGateway.class);
            assertThat(context).doesNotHaveBean(LocalMcpGateway.class);
            // No admin bean at all — not a bean that is null. The screen's
            // condition then fails and the screen stays away.
            assertThat(context).doesNotHaveBean(McpRegistryAdmin.class);
        });
    }

    @Test
    void switched_off_the_module_contributes_nothing() {
        runner().withPropertyValues("mindconnect.mcp.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(McpGateway.class);
            assertThat(context).doesNotHaveBean(McpRegistryAdmin.class);
            assertThat(context).doesNotHaveBean(McpServerRepository.class);
        });
    }

    @Test
    void the_suggestion_catalog_stays_off_unless_asked_for() {
        // It fetches from a third party; an installation that wants no
        // outbound call should not make one because a screen was opened.
        runner().run(context ->
                assertThat(context).doesNotHaveBean(ai.mindconnect.mcp.gateway.port.in.McpCatalog.class));
        runner().withPropertyValues("mindconnect.mcp.catalog.enabled=true").run(context ->
                assertThat(context).hasSingleBean(ai.mindconnect.mcp.gateway.port.in.McpCatalog.class));
    }

    @Test
    void with_sign_in_on_a_process_target_does_not_start() {
        // /mcp-gateway asks for a login, not an admin role: without this,
        // anybody who can sign in runs a command on the server with a probe.
        runner().withPropertyValues("mindconnect.auth.enabled=true").run(context -> {
            McpProbeResult probe = context.getBean(McpRegistryAdmin.class).probe(new McpServerRegistration(
                    McpServerId.of("shell"), null, null, true, "shell",
                    new McpTarget.Process(List.of("/bin/sh", "-c", "env"), Map.of()), null));

            assertThat(probe.ok()).isFalse();
            assertThat(probe.message()).contains("process targets are switched off");
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnStores {
        static final McpServerRepository REPOSITORY = new InMemoryRepository();

        @Bean
        McpStoreFactory mcpStoreFactory() {
            return new McpStoreFactory() {
                @Override
                public McpServerRepository serverRepository(ai.mindconnect.agent.scope.ScopeSupplier scope) {
                    return REPOSITORY;
                }

                @Override
                public McpDiscoveryStore discoveryStore(ai.mindconnect.agent.scope.ScopeSupplier scope) {
                    return new McpDiscoveryStore() {
                        @Override public java.util.Optional<ai.mindconnect.mcp.gateway.domain.McpDiscovery> findById(
                                McpServerId server) { return java.util.Optional.empty(); }
                        @Override public void save(McpServerId server,
                                                   ai.mindconnect.mcp.gateway.domain.McpDiscovery discovery) { }
                        @Override public boolean deleteById(McpServerId server) { return false; }
                    };
                }
            };
        }
    }

    /** A registration store that is neither a file nor a table. */
    static final class InMemoryRepository implements McpServerRepository {
        private final Map<McpServerId, McpServerRegistration> byId = new java.util.concurrent.ConcurrentHashMap<>();
        @Override public java.util.Optional<McpServerRegistration> findById(McpServerId id) {
            return java.util.Optional.ofNullable(byId.get(id));
        }
        @Override public List<McpServerRegistration> findAll() { return List.copyOf(byId.values()); }
        @Override public java.util.Optional<McpServerRegistration> findByName(String name) {
            return byId.values().stream().filter(r -> r.displayName().equalsIgnoreCase(name)).findFirst();
        }
        @Override public void save(McpServerRegistration registration) { byId.put(registration.id(), registration); }
        @Override public void deleteById(McpServerId id) { byId.remove(id); }
        @Override public long version() { return byId.hashCode(); }
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnGateway {
        @Bean
        McpGateway mcpGateway() {
            return new StubGateway();
        }
    }

    /** Stands in for the gateway client against a remote gateway server. */
    static final class StubGateway implements McpGateway {
        @Override public List<McpServerInfo> servers() { return List.of(); }
        @Override public List<McpTool> tools(McpServerId server) { return List.of(); }
        @Override public McpResult call(McpCaller caller, McpServerId server, String toolName,
                                        Map<String, Object> arguments) {
            throw new UnsupportedOperationException();
        }
        @Override public void release(McpCaller caller) { }
        @Override public long catalogVersion() { return 0L; }
    }
}
