package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** {@code mindconnect.agent.stateless.llm-config-name}: the model of titles and summaries; unset or blank, none. */
class BackgroundModelPropertyTest {

    @TempDir
    Path dataDirectory;

    @Test
    void the_property_names_the_background_model() {
        run(background -> assertThat(background).contains(BackgroundModel.named("small")),
                "mindconnect.agent.stateless.llm-config-name=small");
    }

    @Test
    void unset_or_blank_there_is_none() {
        run(background -> assertThat(background).isEmpty());
        run(background -> assertThat(background).isEmpty(), "mindconnect.agent.stateless.llm-config-name= ");
    }

    private void run(Consumer<Optional<BackgroundModel>> check, String... properties) {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.migrations.enabled=false")
                .withPropertyValues(properties)
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })))
                .run(context -> check.accept(context.getBean(PluginRegistry.class).find(BackgroundModel.class)));
    }
}
