package ai.mindconnect.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PluginTest {

    interface Greeter {
        String greet();
    }

    @Test
    void a_plugin_made_from_a_name_and_an_install_carries_the_name_and_provides_what_it_installs() {
        Plugin plugin = Plugin.provides("greeter", registry -> registry.provide(Greeter.class, () -> () -> "hello"));
        DefaultPluginRegistry registry = new DefaultPluginRegistry();

        registry.install(plugin);
        registry.start();

        assertThat(plugin.name()).isEqualTo("greeter");
        assertThat(registry.get(Greeter.class).greet()).isEqualTo("hello");
    }

    @Test
    void a_service_provided_by_such_a_plugin_takes_the_place_of_a_default() {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.install(Plugin.provides("default", into -> into.provideDefault(Greeter.class, () -> () -> "default")));

        registry.install(Plugin.provides("own", into -> into.provide(Greeter.class, () -> () -> "own")));
        registry.start();

        assertThat(registry.get(Greeter.class).greet()).isEqualTo("own");
    }
}
