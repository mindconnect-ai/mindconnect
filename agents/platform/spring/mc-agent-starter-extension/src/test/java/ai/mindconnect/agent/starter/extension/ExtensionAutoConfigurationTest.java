package ai.mindconnect.agent.starter.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.extension.plugin.ExtensionPlugin;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.extension.service.ExtensionToolRegistry;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** With this starter the runtime has extensions: the plugin is found on the class path, as the stores are. */
class ExtensionAutoConfigurationTest {

    @TempDir
    Path dataDirectory;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.migrations.enabled=false")
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                        // A layer of the application's own: the namespace's decision still has the last word.
                        registry.contribute(ToolRegistryPlugin.Layer.class, tools -> tools);
                    }
                });
    }

    @Test
    void the_runtime_has_the_extensions_their_audit_and_their_check_and_their_layer_is_outermost() {
        runner().withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, ExtensionAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(registry.plugin(ExtensionPlugin.class)).isNotNull();
                    assertThat(registry.find(ExtensionService.class)).isPresent();
                    assertThat(registry.find(ExtensionAudit.class)).isPresent();
                    assertThat(registry.find(ContributionChecker.class)).isPresent();
                    assertThat(context).as("asked of the runtime").doesNotHaveBean(ExtensionService.class);
                    List<ToolRegistryPlugin.Layer> layers = registry.all(ToolRegistryPlugin.Layer.class);
                    assertThat(layers.get(layers.size() - 1).over(mock(ToolRegistry.class)))
                            .isInstanceOf(ExtensionToolRegistry.class);
                });
    }
}
