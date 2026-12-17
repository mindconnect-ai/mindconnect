package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.util.ClassUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The runtime in the application context: the runtime, its registry and its scope supplier are beans, and
 * of what the registry provides only the mapper beside them, which Spring wants. Every other service is
 * asked of the runtime; the application hands its own the other way, as a bean the runtime takes up.
 */
class RuntimeBeansTest {

    @TempDir
    Path dataDirectory;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory")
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

    @Test
    void of_the_runtimes_services_only_the_runtime_the_registry_the_scope_and_the_mapper_are_beans() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(LocalManagementRuntime.class).hasSingleBean(PluginRegistry.class)
                    .hasSingleBean(ThreadBoundScopeSupplier.class);
            PluginRegistry registry = context.getBean(PluginRegistry.class);
            assertThat(context.getBean(SessionAutoConfiguration.OBJECT_MAPPER, ObjectMapper.class))
                    .isSameAs(registry.get(ObjectMapper.class));
            assertThat(context.getBean(JsonMapperFactory.class)).isSameAs(registry.get(JsonMapperFactory.class));
            Map<String, Object> beans = context.getBeansOfType(Object.class);
            assertThat(beans.entrySet()).filteredOn(bean -> providedByTheRegistry(registry, bean.getValue()))
                    .extracting(Map.Entry::getKey)
                    .isSubsetOf("managementRuntime", "pluginRegistry", "scopeSupplier", SessionAutoConfiguration.OBJECT_MAPPER,
                            "jsonMapperFactory");
        });
    }

    @Test
    void a_resolver_a_plugin_hands_in_is_the_runtimes_and_no_bean() {
        EnvVarResolver own = EnvVarResolver.of(Map.of("A", "own"));
        runner().withBean("ownResolver", Plugin.class, () -> Plugin.of("own-resolver",
                registry -> registry.provide(EnvVarResolver.class, () -> own))).run(context -> {
            assertThat(context.getBean(PluginRegistry.class).get(EnvVarResolver.class)).isSameAs(own);
            assertThat(context.getBeansOfType(EnvVarResolver.class)).isEmpty();
        });
    }

    /** Whether the bean is of a type the registry provides: its class, a superclass or an interface. */
    private static boolean providedByTheRegistry(PluginRegistry registry, Object bean) {
        for (Class<?> type = bean.getClass(); type != null; type = type.getSuperclass()) {
            if (registry.provides(type)) {
                return true;
            }
        }
        return ClassUtils.getAllInterfacesForClassAsSet(bean.getClass()).stream().anyMatch(registry::provides);
    }
}
