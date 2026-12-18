package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import javax.sql.DataSource;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The runtime the starter builds holds, per persistence, the plugins, services, contributions and
 * hooks it held when the starter still installed every plugin itself; the files below
 * {@code installed-plugins/} differ from that runtime only where the runtime builder took over: the
 * plugins without contributions, hooks or a rival service stand elsewhere in the list, the scope is
 * the host's, the data directory is set in code and two more settings are read. A plugin moved in
 * the list shows here; so does a contribution or a hook whose order changed, which changes a prompt
 * or the tools offered. Postgres persistence is told in {@code mc-agent-starter-postgres}, which
 * brings its stores.
 */
class InstalledPluginsTest {

    @TempDir
    Path dataDirectory;

    @ParameterizedTest
    @ValueSource(strings = {"file", "memory"})
    void the_runtime_holds_what_it_held_before(String persistence) {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.namespace=acme",
                        "mindconnect.persistence=" + persistence,
                        "mindconnect.migrations.enabled=false",
                        "mindconnect.sessions.delete-directory=true")
                // Each store in Postgres opens its table when made: nothing here may open a connection.
                .withBean(LazyInitializationBeanFactoryPostProcessor.class, LazyInitializationBeanFactoryPostProcessor::new)
                .withBean("testDataSource", Plugin.class, () -> Plugin.of("test-data-source",
                        registry -> registry.provide(DataSource.class, UnreachableDataSource::new)))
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
                .run(context -> assertThat(InstalledPlugins.keptAs(persistence, InstalledPlugins.of(
                        context.getBean(PluginRegistry.class)).replace(dataDirectory.toString(), "<data>")))
                        .isEqualTo(expected(persistence)));
    }

    private static String expected(String persistence) throws IOException {
        try (InputStream in = InstalledPluginsTest.class.getResourceAsStream(
                "/installed-plugins/" + persistence + ".txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
