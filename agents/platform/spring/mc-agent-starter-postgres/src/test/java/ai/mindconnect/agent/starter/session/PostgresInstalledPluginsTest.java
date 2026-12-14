package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.starter.postgres.pg.PostgresPersistence;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The runtime the session starter builds on the Postgres stores of this starter holds the plugins,
 * services, contributions and hooks it held when the session starter still named them itself
 * ({@code installed-plugins/postgres.txt}); the file and memory installations are held to theirs in
 * the session starter.
 */
class PostgresInstalledPluginsTest {

    @TempDir
    Path dataDirectory;

    @Test
    void the_runtime_holds_what_it_held_before() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withBean("postgresDatabase", Plugin.class, PostgresPersistence::database)
                .withBean("postgresDataSources", Plugin.class, PostgresPersistence::dataSources)
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.namespace=acme",
                        "mindconnect.persistence=postgres",
                        "mindconnect.migrations.enabled=false",
                        "mindconnect.sessions.delete-directory=true",
                        // The credentials read their store when they start, which would open a connection.
                        "mindconnect.persistence.credentials.kind=memory")
                // Each store in Postgres opens its table when made: nothing here may open a connection.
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
                })
                .run(context -> assertThat(InstalledPlugins.of(context.getBean(PluginRegistry.class))
                        .replace(dataDirectory.toString(), "<data>"))
                        .isEqualTo(expected()));
    }

    private static String expected() throws IOException {
        try (InputStream in = PostgresInstalledPluginsTest.class.getResourceAsStream("/installed-plugins/postgres.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
