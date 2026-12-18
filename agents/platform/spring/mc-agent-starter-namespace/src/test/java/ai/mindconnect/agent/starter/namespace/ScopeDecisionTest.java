package ai.mindconnect.agent.starter.namespace;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Which scope the runtime works in: the session starter alone fixes it to the configured namespace; with this
 * starter it is strict, a server's, which refuses a thread with no scope bound. The session starter decides, from
 * the {@code StrictScope} bean this starter declares, whatever the order of the configurations.
 */
class ScopeDecisionTest {

    @TempDir
    Path dataDirectory;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.namespace=acme")
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }

    @Test
    void the_session_starter_alone_works_in_the_configured_namespace() {
        runner().withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class)).run(context -> {
            ThreadBoundScopeSupplier scope = context.getBean(ThreadBoundScopeSupplier.class);
            assertThat(scope.home().map(Scope::namespace)).contains(new Namespace("acme"));
            assertThat(context.getBean(PluginRegistry.class).get(ai.mindconnect.agent.scope.ScopeSupplier.class))
                    .isSameAs(scope);
        });
    }

    @Test
    void with_the_namespace_starter_the_scope_is_strict() {
        runner().withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, NamespaceAutoConfiguration.class))
                .run(context -> {
                    ThreadBoundScopeSupplier scope = context.getBean(ThreadBoundScopeSupplier.class);
                    assertThat(scope.home()).isEmpty();
                    assertThat(scope.isBound()).isFalse();
                    assertThat(context.getBean(PluginRegistry.class).get(ai.mindconnect.agent.scope.ScopeSupplier.class))
                            .isSameAs(scope);
                });
    }

    /** The namespace starter's configuration taken before or after the session starter's: strict either way. */
    @Test
    void the_decision_does_not_hang_on_the_order_of_the_configurations() {
        runner().withUserConfiguration(SessionAutoConfiguration.class, NamespaceAutoConfiguration.class)
                .run(context -> assertThat(context.getBean(ThreadBoundScopeSupplier.class).home()).isEmpty());
        runner().withUserConfiguration(NamespaceAutoConfiguration.class, SessionAutoConfiguration.class)
                .run(context -> assertThat(context.getBean(ThreadBoundScopeSupplier.class).home()).isEmpty());
    }

    /** A scope of the application's own beside the namespace starter must be strict: one with a home is refused. */
    @Test
    void an_applications_scope_with_a_home_beside_the_namespace_starter_fails_the_start() {
        runner().withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, NamespaceAutoConfiguration.class))
                .withBean(ai.mindconnect.agent.scope.ScopeSupplier.class,
                        () -> ai.mindconnect.agent.scope.ScopeSupplier.withHome(new Namespace("acme")))
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("StrictScope").hasMessageContaining("home namespace"));
        runner().withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, NamespaceAutoConfiguration.class))
                .withBean(ai.mindconnect.agent.scope.ScopeSupplier.class, ai.mindconnect.agent.scope.ScopeSupplier::strict)
                .run(context -> assertThat(context).hasNotFailed());
    }
}
