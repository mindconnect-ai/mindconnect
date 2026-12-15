package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Sign-in off: the dev user is the installation's admin and the open default namespace's users oversee each
 * other, unless the access properties say otherwise. Sign-in on: nothing opens by default.
 */
class SignInOffAccessTest {

    @TempDir
    Path dataDirectory;

    @Test
    void without_sign_in_the_dev_user_is_admin_and_the_overseers_are_on() {
        run(registry -> {
            assertThat(registry.getSetting(AccessPlugin.INSTALLATION_ADMINS)).isEqualTo("mc_user");
            assertThat(registry.getSetting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS)).isTrue();
        });
        run(registry -> assertThat(registry.getSetting(AccessPlugin.INSTALLATION_ADMINS)).isEqualTo("ada"),
                "mindconnect.auth.dev-user=ada");
    }

    @Test
    void with_sign_in_nothing_is_open_by_default() {
        run(registry -> {
            assertThat(registry.getSetting(AccessPlugin.INSTALLATION_ADMINS)).isEmpty();
            assertThat(registry.getSetting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS)).isFalse();
        }, "mindconnect.auth.enabled=true", "mindconnect.auth.dev-user=ada");
    }

    @Test
    void the_access_properties_win() {
        run(registry -> {
            assertThat(registry.getSetting(AccessPlugin.INSTALLATION_ADMINS)).isEqualTo("bob");
            assertThat(registry.getSetting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS)).isFalse();
        }, "mindconnect.access.installation-admins=bob", "mindconnect.access.open-default-namespace-overseers=false");
    }

    private void run(Consumer<PluginRegistry> check, String... properties) {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.migrations.enabled=false")
                .withPropertyValues(properties)
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })))
                .run(context -> check.accept(context.getBean(PluginRegistry.class)));
    }
}
