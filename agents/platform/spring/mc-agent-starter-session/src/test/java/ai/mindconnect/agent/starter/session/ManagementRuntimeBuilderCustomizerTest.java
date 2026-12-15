package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** What plugin beans cannot decide on the starter's builder, a customizer bean decides before it installs. */
class ManagementRuntimeBuilderCustomizerTest {

    @TempDir
    Path dataDirectory;

    /** One of two alternatives of one name, providing what it is. */
    record Greeting(String text) {
    }

    private static Plugin greeting(String implementation) {
        return new Plugin() {
            @Override
            public String name() {
                return "greeting";
            }

            @Override
            public String implementation() {
                return implementation;
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.provide(Greeting.class, () -> new Greeting(implementation));
            }
        };
    }

    @Test
    void two_plugins_of_one_name_fail_the_start_until_a_customizer_prefers_one() {
        ApplicationContextRunner both = runner()
                .withBean("plainGreeting", Plugin.class, () -> greeting("plain"))
                .withBean("politeGreeting", Plugin.class, () -> greeting("polite"));

        both.run(context -> assertThat(context).hasFailed());
        both.withBean(ManagementRuntimeBuilderCustomizer.class,
                        () -> builder -> builder.preferPlugin("greeting", "polite"))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PluginRegistry.class).get(Greeting.class).text()).isEqualTo("polite");
                });
    }

    @Test
    void a_customizer_leaves_one_of_the_installations_own_plugins_out() {
        runner().withBean(ManagementRuntimeBuilderCustomizer.class,
                        () -> builder -> builder.without(SessionAttachmentPlugin.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(InstalledPlugins.of(context.getBean(PluginRegistry.class)))
                            .doesNotContain("session-attachments");
                });
        runner().run(context -> assertThat(InstalledPlugins.of(context.getBean(PluginRegistry.class)))
                .contains("session-attachments"));
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence.kind=memory",
                        "mindconnect.migrations.enabled=false")
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }
}
