package ai.mindconnect.plugin;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import ai.mindconnect.plugin.hook.AfterHook;
import ai.mindconnect.plugin.hook.AroundHook;
import ai.mindconnect.plugin.hook.BeforeHook;
import ai.mindconnect.plugin.hook.HookPoint;
import ai.mindconnect.plugin.setting.Setting;

/**
 * One installable capability: trusted code the operator installs. A plugin
 * owns its code and configuration and steps into its host through the
 * services it provides, the contributions it makes and the hooks it
 * registers.
 *
 * <p>A plugin is the one class of its module that knows the registry. It
 * takes what the module needs out of it and builds the module's classes
 * with their constructors — those classes get what they depend on handed
 * in and never see a registry.
 */
public interface Plugin {

    /**
     * A plugin without a class of its own: {@code name} and what it installs, such as
     * {@code Plugin.of("my-clock", registry -> registry.provide(Clock.class, Clock::systemUTC))}.
     * One install may provide several services, offer defaults, contribute or hook the start; what
     * declares settings or required services is a class.
     */
    static Plugin of(String name, Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void install(PluginRegistry registry) {
                install.accept(registry);
            }
        };
    }

    /**
     * A plugin that only wraps {@code point} with {@code hook}: one hook without a class of its
     * own, such as {@code builder.plugin(Plugin.around(SessionHook.MODEL_CALL, (call, next) -> ...))}.
     */
    static <C, R> Plugin around(HookPoint<C, R> point, AroundHook<C, R> hook) {
        return new HookPlugin("around", point, registry -> registry.around(point, hook));
    }

    /** A plugin that only steps in before {@code point} with {@code hook}; see {@link #around}. */
    static <C, R> Plugin before(HookPoint<C, R> point, BeforeHook<C, R> hook) {
        return new HookPlugin("before", point, registry -> registry.before(point, hook));
    }

    /** A plugin that only steps in after {@code point} with {@code hook}; see {@link #around}. */
    static <C, R> Plugin after(HookPoint<C, R> point, AfterHook<C, R> hook) {
        return new HookPlugin("after", point, registry -> registry.after(point, hook));
    }

    /** {@link #around(HookPoint, AroundHook)} at {@code order}; see {@link Ordered}. */
    static <C, R> Plugin around(HookPoint<C, R> point, AroundHook<C, R> hook, int order) {
        return new HookPlugin("around", point, registry -> registry.around(point, hook, order));
    }

    /** {@link #before(HookPoint, BeforeHook)} at {@code order}; see {@link Ordered}. */
    static <C, R> Plugin before(HookPoint<C, R> point, BeforeHook<C, R> hook, int order) {
        return new HookPlugin("before", point, registry -> registry.before(point, hook, order));
    }

    /** {@link #after(HookPoint, AfterHook)} at {@code order}; see {@link Ordered}. */
    static <C, R> Plugin after(HookPoint<C, R> point, AfterHook<C, R> hook, int order) {
        return new HookPlugin("after", point, registry -> registry.after(point, hook, order));
    }

    /** The implementation a plugin that is no alternative of another has. */
    String DEFAULT_IMPLEMENTATION = "default";

    /**
     * Stable name. Plugins of one name are alternatives of each other, one {@link #implementation()} each: one of
     * them is installed — see {@link PluginRegistry#preferPlugin}.
     */
    String name();

    /** Which of the alternatives under its {@link #name()} this is: a short stable text, such as {@code "postgres"}. */
    default String implementation() {
        return DEFAULT_IMPLEMENTATION;
    }

    /**
     * The services this plugin cannot work without. Whoever provides them
     * may be installed before or after it; that each has a provider is
     * checked once, when the host starts — a missing service is an error
     * while starting, not in the middle of the first request.
     */
    default Set<Class<?>> requires() {
        return Set.of();
    }

    /**
     * The settings this plugin reads. Declared so that the host knows which
     * exist: a required one that is not set, or one set to text that cannot
     * be read, is an error while starting, and a key no plugin declared is
     * named as unknown.
     */
    default List<Setting<?>> settings() {
        return List.of();
    }

    /**
     * Steps into the host: provides, contributes, hooks, reads its settings. Looks up nothing of other
     * plugins here — the order of the installs is the registry's — only in the factories and hooks it
     * registers, which run once every plugin is installed. What it does at the start, it does in a hook of
     * {@link RegistryHook#START}; what it lets go of at the end, in one of {@link RegistryHook#CLOSE}.
     */
    void install(PluginRegistry registry);
}
