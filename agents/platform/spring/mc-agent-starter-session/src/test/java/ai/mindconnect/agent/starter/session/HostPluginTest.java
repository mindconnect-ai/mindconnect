package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.NamedLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's own services reach the runtime through one door, its {@link Plugin} beans: a bean of the
 * same type alone is not taken up. Once the context is up a tool may still ask for a bean of the application.
 */
class HostPluginTest {

    @TempDir
    Path dataDirectory;

    @Test
    void a_data_source_a_plugin_hands_in_is_the_runtimes() {
        DataSource own = new UnreachableDataSource();
        runner().withBean("ownDataSource", Plugin.class, () -> Plugin.of("own-data-source",
                registry -> registry.provide(DataSource.class, () -> own))).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PluginRegistry.class).get(DataSource.class)).isSameAs(own);
        });
    }

    @Test
    void a_data_source_bean_alone_is_not_the_runtimes() {
        runner().withBean("own", DataSource.class, UnreachableDataSource::new)
                .run(context -> assertThat(context.getBean(PluginRegistry.class).find(DataSource.class)).isEmpty());
    }

    @Test
    void a_resolver_a_plugin_hands_in_wins_over_the_runtimes_own() {
        EnvVarResolver own = EnvVarResolver.of(Map.of("A", "own"));
        runner().withBean("ownResolver", Plugin.class, () -> Plugin.of("own-resolver",
                registry -> registry.provide(EnvVarResolver.class, () -> own))).run(context ->
                assertThat(context.getBean(PluginRegistry.class).get(EnvVarResolver.class)).isSameAs(own));
        runner().withBean(EnvVarResolver.class, () -> own).run(context ->
                assertThat(context.getBean(PluginRegistry.class).get(EnvVarResolver.class)).isNotSameAs(own));
    }

    @Test
    void a_provider_a_plugin_contributes_may_be_named_by_a_config_and_serves_its_chat_model() {
        NamedLlmModelProvider echo = new NamedLlmModelProvider("LOCAL_ECHO");
        LlmChatModel model = (endpoint, request, handler, cancellation, listener) -> { };
        ApplicationContextRunner named = runner().withPropertyValues(
                "mindconnect.llm.configs.echo.provider=local-echo", "mindconnect.llm.configs.echo.model=echo-1",
                "mindconnect.llm.configs.echo.base-url=http://localhost:7777");

        named.withBean("echoModel", Plugin.class, () -> Plugin.of("echo-model", registry -> {
            registry.contribute(LlmModelProvider.class, echo);
            registry.contribute(LlmModelBundle.class, () -> Map.of(echo.providerId(), model));
        })).run(context -> {
            assertThat(context).hasNotFailed();
            PluginRegistry registry = context.getBean(PluginRegistry.class);
            assertThat(registry.get(LlmConfigRepository.class).findByName("echo").orElseThrow().provider()).isEqualTo(echo);
            assertThat(registry.get(LlmModelBundle.class).chatModel()).containsEntry(echo.providerId(), model);
        });
        // Read while the runtime is built: a provider no plugin contributes still stops the start.
        named.run(context -> assertThat(context).hasFailed().getFailure()
                .hasStackTraceContaining("mindconnect.llm.configs.echo.provider 'local-echo' is no provider"));
    }

    /**
     * The runtime asks Spring for its plugins and the mapper's customizers alone, and whether a {@link StrictScope}
     * asks for a strict scope, which is no service; the context it gets is for the tools.
     */
    @Test
    void the_runtime_is_built_from_plugins_and_customizers_alone() {
        Method build = Arrays.stream(SessionAutoConfiguration.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("managementRuntime")).findFirst().orElseThrow();
        assertThat(build.getParameterTypes()).doesNotContain(BeanFactory.class)
                .filteredOn(type -> type == ObjectProvider.class).hasSize(3);
        assertThat(Arrays.stream(build.getGenericParameterTypes()).map(Object::toString)
                .filter(type -> type.contains("ObjectProvider")))
                .containsExactly("org.springframework.beans.factory.ObjectProvider<ai.mindconnect.plugin.Plugin>",
                        "org.springframework.beans.factory.ObjectProvider<ai.mindconnect.jackson.plugin.JsonMapperCustomizer>",
                        "org.springframework.beans.factory.ObjectProvider<ai.mindconnect.agent.starter.session.StrictScope>");
        assertThat(build.getParameterTypes()).contains(ApplicationContext.class);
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
