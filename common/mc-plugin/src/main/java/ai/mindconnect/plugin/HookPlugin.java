package ai.mindconnect.plugin;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import ai.mindconnect.plugin.hook.HookPoint;

/**
 * A plugin that registers one hook and nothing else, made by {@link Plugin#around},
 * {@link Plugin#before} and {@link Plugin#after}. Each has a name of its own, since a
 * registry keeps one plugin per name: two hooks at one point are two plugins.
 */
final class HookPlugin implements Plugin {

    private static final AtomicLong NEXT = new AtomicLong();

    private final String name;
    private final Consumer<PluginRegistry> registration;

    HookPlugin(String kind, HookPoint<?, ?> point, Consumer<PluginRegistry> registration) {
        this.name = kind + " " + point.name() + " #" + NEXT.incrementAndGet();
        this.registration = registration;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void install(PluginRegistry registry) {
        registration.accept(registry);
    }
}
