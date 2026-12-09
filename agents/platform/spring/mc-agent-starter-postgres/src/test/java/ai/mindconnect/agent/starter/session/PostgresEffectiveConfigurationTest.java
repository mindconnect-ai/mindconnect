package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;

import ai.mindconnect.agent.plugin.toolregistry.ToolSettingSource;
import ai.mindconnect.agent.starter.postgres.pg.PostgresPersistence;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.starter.session.PostgresTaskQueue;

/**
 * What the session starter makes of a Postgres installation with the stores this starter brings, read
 * off the runtime's behaviour; the file and memory installations are told in the session starter.
 */
class PostgresEffectiveConfigurationTest {

    @TempDir
    Path dataDirectory;

    /**
     * A Postgres installation, as far as it goes without a database: the stores are made on first
     * use, so the runtime is built, and what it would keep where is read off its services.
     */
    @Test
    void a_postgres_installation_keeps_its_uploads_in_the_database_unless_told_otherwise() {
        postgres().run(context -> {
            PluginRegistry registry = context.getBean(PluginRegistry.class);
            assertThat(registry.get(ToolSettingSource.class).get("fileStoreBackend")).contains("postgres");
            // The store in the database opens its table when it is made: it is the one asked.
            assertThatThrownBy(() -> registry.get(FileStore.class)).hasStackTraceContaining("PgFileStore.initSchema");
            assertThat(registry.get(LlmRepositoryFactory.class).getClass().getSimpleName())
                    .isEqualTo("PgLlmRepositoryFactory");
            assertThat(registry.get(LlmScopeSupplier.class).namespace()).isEqualTo("acme");
        });
        postgres().withPropertyValues("mindconnect.file-store.backend=filesystem").run(context -> {
            PluginRegistry registry = context.getBean(PluginRegistry.class);
            assertThat(registry.get(ToolSettingSource.class).get("fileStoreBackend")).contains("file");
            assertThat(registry.get(FileStore.class).getClass().getSimpleName()).isEqualTo(FILE_STORE);
        });
    }

    /** Postgres persistence on a database nobody reaches: nothing here may open a connection. */
    private ApplicationContextRunner postgres() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withBean(PostgresTaskQueue.class, () -> PostgresPersistence.taskQueue(new StandardEnvironment()))
                .withBean("postgresDatabase", Plugin.class, PostgresPersistence::database)
                .withBean("postgresDataSources", Plugin.class, PostgresPersistence::dataSources)
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.namespace=acme",
                        "mindconnect.persistence=postgres",
                        "mindconnect.migrations.enabled=false")
                // The exports are made when asked: each store in Postgres opens its table when made.
                .withBean(LazyInitializationBeanFactoryPostProcessor.class, LazyInitializationBeanFactoryPostProcessor::new)
                .withInitializer(UnreachableDataSource::withoutRuntimeWork)
                .withBean(DataSource.class, () -> new UnreachableDataSource())
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                    }
                });
    }

    /** The file store a file installation keeps its uploads in when no backend is named. */
    private static final String FILE_STORE = "FilesystemFileStore";
}
