package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.starter.session.export.RuntimeExports;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.TaskQueue;

/** The runtime's services in the application context: by the names, types and conditions the application knew. */
class RegistryExportRegistrarTest {

    @TempDir
    Path dataDirectory;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, Later.class))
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
    void an_export_is_the_registrys_service_under_its_name_and_by_the_types_the_application_injects() {
        runner().run(context -> {
            PluginRegistry registry = context.getBean(PluginRegistry.class);
            assertThat(context.getBean("runtimeSessionService")).isSameAs(registry.get(SessionService.class));
            assertThat(context.getBean(SessionService.class)).isSameAs(registry.get(SessionService.class));
            assertThat(context.getBean(LocalTaskQueue.class)).isSameAs(registry.get(TaskQueue.class));
            assertThat(context.getBean("taskQueue")).isSameAs(registry.get(TaskQueue.class));
            assertThat(context.getBean(EnvVarResolver.class)).isSameAs(registry.get(EnvVarResolver.class));
        });
    }

    @Test
    void what_nobody_injects_is_asked_of_the_runtime_not_of_the_context() {
        runner().run(context -> {
            assertThat(context).doesNotHaveBean("llmChat");
            assertThat(context).doesNotHaveBean(DefaultLlmChatGateway.class);
            assertThat(context.getBean(PluginRegistry.class).get(DefaultLlmChatGateway.class)).isNotNull();
        });
    }

    @Test
    void an_export_of_a_starters_service_is_there_only_with_the_starter() {
        runner().run(context -> assertThat(context).doesNotHaveBean("namespaceService"));
        runner().withUserConfiguration(NamespaceStarter.class)
                .run(context -> assertThat(context.getBean("namespaceService"))
                        .isSameAs(context.getBean(PluginRegistry.class).get(NamespaceService.class)));
    }

    @Test
    void a_later_configuration_conditional_on_an_export_sees_it() {
        runner().run(context -> assertThat(context).hasBean("seesTheManagement"));
    }

    @Test
    void a_bean_of_the_applications_own_takes_the_place_of_an_export_that_yields() {
        EnvVarResolver own = EnvVarResolver.of(Map.of("A", "own"));
        runner().withBean(EnvVarResolver.class, () -> own).run(context ->
                assertThat(context.getBean(EnvVarResolver.class)).isSameAs(own));
    }

    /** What mc-agent-starter-namespace imports to hand the namespaces to the application. */
    @Configuration(proxyBeanMethods = false)
    @Import(RuntimeExports.Namespaces.class)
    static class NamespaceStarter {
    }

    /** An auto-configuration after the runtime's, as the registry and workflow starters are. */
    @AutoConfiguration(after = SessionAutoConfiguration.class)
    static class Later {

        @Bean
        @ConditionalOnBean(AgentManagement.class)
        String seesTheManagement() {
            return "yes";
        }
    }
}
