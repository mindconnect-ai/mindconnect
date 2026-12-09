package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/** The runtime as a container: it hands out the services its registry provides, and closes. */
class PluginSessionRuntimeTest {

    private static <T> T none(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (service, method, arguments) -> null));
    }

    @Test
    void the_runtime_hands_out_the_session_service_and_the_turn_service_of_its_registry() {
        SessionService sessionService = none(SessionService.class);
        TurnService turnService = none(TurnService.class);
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionService.class, () -> sessionService);
        registry.provide(TurnService.class, () -> turnService);

        SessionRuntime runtime = new PluginSessionRuntime(registry, () -> { });

        assertThat(runtime.sessionService()).isSameAs(sessionService);
        assertThat(runtime.turnService()).isSameAs(turnService);
    }

    @Test
    void closing_stops_the_workers_and_then_closes_the_registry() {
        List<String> closed = new ArrayList<>();
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new Plugin() {
            @Override
            public String name() {
                return "closing";
            }

            @Override
            public void install(PluginRegistry installedIn) {
            }

            @Override
            public void close() {
                closed.add("registry");
            }
        });
        registry.start();

        new PluginSessionRuntime(registry, () -> closed.add("workers")).close();

        assertThat(closed).containsExactly("workers", "registry");
    }
}
