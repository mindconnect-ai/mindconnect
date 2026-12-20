package ai.mindconnect.plugin;

import ai.mindconnect.plugin.hook.AfterHook;
import ai.mindconnect.plugin.hook.BeforeHook;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.plugin.hook.HookPoint;

/**
 * The places in a registry's life a plugin may attach to, run by the registry itself. A plugin hooks them in
 * its {@link Plugin#install install}, as it hooks the points of a session; the order of its hooks is the
 * {@linkplain Ordered order} they state, of one order the order they were registered in.
 *
 * <p>In the order a registry passes them: each plugin's install, the start, the close.
 */
public final class RegistryHook {

    /**
     * A plugin is installed: the work is its install, the context the plugin, once per plugin. Only to be
     * observed, by a {@linkplain PluginRegistry#listen listener} — what was installed, for a log; the registry
     * refuses a before, after or around hook here, and a listener that installs, provides, contributes or
     * hooks while it is told.
     */
    public static final HookPoint<Plugin, Void> INSTALL = HookPoint.of("registry.install");

    /**
     * The registry starts, once every plugin is installed and every required service and setting is there.
     * Its {@code before} hooks prepare, in order: migrate the data, seed it, check, bind the tools. Its
     * {@code after} hooks take up the work that runs by itself — workers on a queue, sweeps — in the reverse
     * order, as after-hooks run, once every plugin has prepared. A hook that fails fails the start: the registry
     * closes, and is not started again.
     */
    public static final HookPoint<PluginRegistry, Void> START = HookPoint.of("registry.start");

    /**
     * The registry closes, once: its {@code after} hooks in the reverse order, so the plugin installed last
     * closes first. A hook that fails is logged, and the others still run.
     */
    public static final HookPoint<PluginRegistry, Void> CLOSE = HookPoint.of("registry.close");

    private RegistryHook() {
    }

    /** A before-hook of {@link #START} that does {@code step} and lets the start go on. */
    public static BeforeHook<PluginRegistry, Void> preparing(Runnable step) {
        return registry -> {
            step.run();
            return BeforeOutcome.proceed(registry);
        };
    }

    /** An after-hook of {@link #START} that takes up the work {@code step} begins. */
    public static AfterHook<PluginRegistry, Void> working(Runnable step) {
        return (registry, none) -> {
            step.run();
            return none;
        };
    }

    /** An after-hook of {@link #CLOSE} that lets go of what {@code step} closes. */
    public static AfterHook<PluginRegistry, Void> closing(Runnable step) {
        return working(step);
    }
}
