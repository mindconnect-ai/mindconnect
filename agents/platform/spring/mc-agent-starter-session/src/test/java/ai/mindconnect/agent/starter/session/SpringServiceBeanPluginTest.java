package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The beans an application lists become services of the runtime, made when first asked for. */
class SpringServiceBeanPluginTest {

    @TempDir
    Path dataDirectory;

    /** A service of the application's own. */
    interface MailAccounts {
        String owner();
    }

    /** One that works with the runtime it is a service of. */
    static class RuntimeMailAccounts implements MailAccounts {

        private final LocalManagementRuntime runtime;

        RuntimeMailAccounts(LocalManagementRuntime runtime) {
            this.runtime = runtime;
        }

        @Override
        public String owner() {
            return runtime.scopeSupplier().namespace().value();
        }
    }

    @Test
    void an_offered_bean_that_needs_the_runtime_is_the_registrys_service() {
        runner().withBean(RuntimeMailAccounts.class)
                .withUserConfiguration(OfficeServices.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(registry.provides(MailAccounts.class)).isTrue();
                    assertThat(registry.get(MailAccounts.class)).isSameAs(context.getBean(RuntimeMailAccounts.class));
                    assertThat(registry.get(MailAccounts.class).owner()).isEqualTo("test");
                });
    }

    /** A tool finds it through its environment, from the registry: without the plugin the registry has none. */
    @Test
    void a_tool_gets_the_offered_bean_from_the_registry() {
        runner().withBean(RuntimeMailAccounts.class)
                .withUserConfiguration(OfficeServices.class)
                .run(context -> {
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(registry.get(ToolEnvironment.class).find(MailAccounts.class))
                            .containsSame(context.getBean(RuntimeMailAccounts.class));
                });
        runner().withBean(RuntimeMailAccounts.class).run(context ->
                assertThat(context.getBean(PluginRegistry.class).provides(MailAccounts.class)).isFalse());
    }

    @Test
    void the_installed_plugins_name_it_and_what_it_provides() {
        runner().withBean(RuntimeMailAccounts.class)
                .withUserConfiguration(OfficeServices.class)
                .run(context -> assertThat(InstalledPlugins.of(context.getBean(PluginRegistry.class)))
                        .contains("office-services " + SpringServiceBeanPlugin.class.getName() + "\n")
                        .contains(MailAccounts.class.getName() + " <- office-services\n"));
    }

    @Test
    void two_plugins_that_offer_one_type_fail_the_start() {
        runner().withBean(RuntimeMailAccounts.class)
                .withUserConfiguration(OfficeServices.class)
                .withBean("mailServices", Plugin.class, () -> new SpringServiceBeanPlugin("mail-services",
                        new GenericApplicationContext(), MailAccounts.class))
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining("MailAccounts is provided twice"));
    }

    @Test
    void two_plugins_of_one_name_fail_the_start_as_alternatives_nobody_chose() {
        runner().withBean(RuntimeMailAccounts.class)
                .withUserConfiguration(OfficeServices.class)
                .withBean("moreOfficeServices", Plugin.class, () -> new SpringServiceBeanPlugin("office-services",
                        new GenericApplicationContext(), Runnable.class))
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining("Plugin office-services is added 2 times as spring"));
    }

    @Test
    void a_decorator_wraps_the_offered_bean() {
        runner().withBean(RuntimeMailAccounts.class)
                .withUserConfiguration(OfficeServices.class)
                .withBean("audited", Plugin.class, () -> Plugin.of("audited-mail", registry ->
                        registry.decorate(MailAccounts.class, accounts -> () -> "audited " + accounts.owner())))
                .run(context -> assertThat(context.getBean(PluginRegistry.class).get(MailAccounts.class).owner())
                        .isEqualTo("audited test"));
    }

    @Test
    void a_blank_name_or_no_type_is_refused() {
        ApplicationContext context = new GenericApplicationContext();
        assertThatThrownBy(() -> new SpringServiceBeanPlugin(" ", context, MailAccounts.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpringServiceBeanPlugin("office-services", context))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** As an application lists its service beans. */
    @Configuration(proxyBeanMethods = false)
    static class OfficeServices {

        @Bean
        Plugin officeServices(ApplicationContext context) {
            return new SpringServiceBeanPlugin("office-services", context, MailAccounts.class);
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.namespace=test", "mindconnect.migrations.enabled=false")
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }
}
