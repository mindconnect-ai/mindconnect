package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Who provides a service is decided by whose plugin it is, not by the order: the host's over the runtime's own,
 * and two of one side are a conflict the start names; of alternatives under one name the preferred is installed.
 */
class WhoProvidesTest {

    private static final ModelGateway MODEL = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            throw new UnsupportedOperationException("no turn runs here");
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    /** The host's renderer, in place of the runtime's own default one. */
    private static final class Shouting implements Plugin {
        @Override public String name() {
            return "shouting";
        }

        @Override public void install(PluginRegistry registry) {
            registry.provide(PromptRenderer.class, () -> (template, variables) -> template.toUpperCase());
        }
    }

    private static final class Whispering implements Plugin {
        @Override public String name() {
            return "whispering";
        }

        @Override public void install(PluginRegistry registry) {
            registry.provide(PromptRenderer.class, () -> (template, variables) -> template.toLowerCase());
        }
    }

    private static Plugin counting() {
        return Plugin.of("counting", registry -> registry.contribute(String.class, "counted"));
    }

    private static String rendered(SessionRuntime runtime) {
        return runtime.get(PromptRenderer.class).render("Hello", java.util.Map.of());
    }

    @Test
    void the_host_plugins_in_any_order_give_the_same_services() {
        List<Plugin> plugins = new ArrayList<>(List.of(new Shouting(), counting()));
        List<String> seen = new ArrayList<>();
        Random random = new Random(7);
        for (int round = 0; round < 5; round++) {
            Collections.shuffle(plugins, random);
            try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(MODEL)
                    .plugin(plugins.toArray(Plugin[]::new)).build()) {
                seen.add(rendered(runtime));
            }
        }
        assertThat(seen).containsOnly("HELLO");
    }

    @Test
    void two_host_plugins_for_one_service_fail_the_start() {
        assertThatThrownBy(() -> new SessionRuntimeBuilder().modelGateway(MODEL)
                .plugin(new Shouting(), new Whispering()).build())
                .hasMessageContaining("PromptRenderer is provided twice: by shouting and by whispering. "
                        + "Give them one name, as alternatives of each other, or leave one out.");
    }

    /** The renderer under one name, in two implementations. */
    private static Plugin renderer(String implementation, PromptRenderer renderer) {
        return new Plugin() {
            @Override public String name() {
                return "renderer";
            }

            @Override public String implementation() {
                return implementation;
            }

            @Override public void install(PluginRegistry registry) {
                registry.provide(PromptRenderer.class, () -> renderer);
            }
        };
    }

    @Test
    void of_two_alternatives_the_host_prefers_one_in_either_order() {
        Plugin loud = renderer("loud", (template, variables) -> template.toUpperCase());
        Plugin quiet = renderer("quiet", (template, variables) -> template.toLowerCase());
        for (List<Plugin> order : List.of(List.of(loud, quiet), List.of(quiet, loud))) {
            try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(MODEL).preferPlugin("renderer", "quiet")
                    .plugin(order.toArray(Plugin[]::new)).build()) {
                assertThat(rendered(runtime)).isEqualTo("hello");
            }
        }
    }
}
