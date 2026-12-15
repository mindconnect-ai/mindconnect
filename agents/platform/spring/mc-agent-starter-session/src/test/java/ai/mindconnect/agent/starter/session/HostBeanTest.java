package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's beans the runtime takes as its own — its data source, its resolver — each handed over
 * by a conditional bean Spring wires, so building the runtime asks the context for nothing; and the beans a
 * tool may ask for, once the context is up, without a cycle.
 */
class HostBeanTest {

    @TempDir
    Path dataDirectory;

    @Test
    void a_data_source_of_the_application_is_the_runtimes() {
        DataSource own = new UnreachableDataSource();
        runner().withBean("own", DataSource.class, () -> own).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PluginRegistry.class).get(DataSource.class)).isSameAs(own);
        });
    }

    @Test
    void of_several_data_sources_the_primary_one_is_the_runtimes_and_without_one_none() {
        DataSource primary = new UnreachableDataSource();
        runner().withBean("other", DataSource.class, UnreachableDataSource::new)
                .withBean("primary", DataSource.class, () -> primary, definition -> definition.setPrimary(true))
                .run(context -> assertThat(context.getBean(PluginRegistry.class).get(DataSource.class)).isSameAs(primary));
        runner().withBean("one", DataSource.class, UnreachableDataSource::new)
                .withBean("two", DataSource.class, UnreachableDataSource::new)
                .run(context -> assertThat(context.getBean(PluginRegistry.class).find(DataSource.class)).isEmpty());
    }

    @Test
    void a_resolver_of_the_application_wins_over_the_runtimes_own() {
        EnvVarResolver own = EnvVarResolver.of(Map.of("A", "own"));
        runner().withBean(EnvVarResolver.class, () -> own).run(context ->
                assertThat(context.getBean(PluginRegistry.class).get(EnvVarResolver.class)).isSameAs(own));
        runner().run(context ->
                assertThat(context.getBean(PluginRegistry.class).get(EnvVarResolver.class)).isNotNull());
    }

    @Test
    void a_tool_finds_the_applications_beans_and_the_runtimes_once_the_context_is_up() {
        runner().withBean("greeting", StringBuilder.class, () -> new StringBuilder("hello")).run(context -> {
            assertThat(context).hasNotFailed();
            HostServiceSource host = context.getBean(PluginRegistry.class).get(HostServiceSource.class);
            assertThat(host.find(StringBuilder.class).orElseThrow()).isSameAs(context.getBean(StringBuilder.class));
            assertThat(host.find(LocalManagementRuntime.class).orElseThrow()).isSameAs(context.getBean(LocalManagementRuntime.class));
            assertThat(host.find(Thread.class)).isEmpty();
        });
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.migrations.enabled=false")
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }
}
