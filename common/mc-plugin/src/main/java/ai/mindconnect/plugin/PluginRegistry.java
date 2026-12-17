package ai.mindconnect.plugin;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.plugin.hook.AfterHook;
import ai.mindconnect.plugin.hook.AroundHook;
import ai.mindconnect.plugin.hook.BeforeHook;
import ai.mindconnect.plugin.hook.HookPoint;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * The plugins of one host, what they share and the hooks they registered.
 * Knows nothing about what it hosts.
 *
 * <p>Plugins share two kinds of things, and a type is one or the other. A
 * <b>service</b> has exactly one answer — the model gateway, the session
 * store — and providing it again replaces it. A <b>contribution</b> is one
 * of many — a tool source, a layer of settings — and every plugin's is
 * kept, in {@linkplain Ordered order}; services have none.
 *
 * <p>A host goes through three phases. It <b>adds</b>: plugins with {@link #add}, {@link #preferPlugin},
 * settings with {@link #set} or a {@link SettingSource} service. The registry <b>installs</b> what was added, one
 * plugin per name, at the first look-up or at {@link #start()}. {@link #start()} checks and <b>starts</b> it;
 * {@link #close()} ends it.
 */
public interface PluginRegistry extends AutoCloseable {

    /**
     * Adds a plugin, to be installed later. Of the plugins of one {@linkplain Plugin#name() name} one is installed:
     * the only one added, or the one {@link #preferPlugin} names; where that does not decide, the start fails. A
     * plugin added again — the same object, or one {@linkplain Object#equals equal} to it — is installed once. What is
     * added is installed inside {@link RegistryHook#INSTALL} at the first look-up or at the start: what it registers
     * counts from then on; it may read settings, and looks up no service while it installs. One a plugin adds inside
     * its own install is installed at once.
     *
     * @throws IllegalStateException once the registry starts
     */
    PluginRegistry add(Plugin plugin);

    /** The installed plugin of the given class. */
    <P extends Plugin> P plugin(Class<P> type);

    /**
     * Offers a service as a lazy singleton. A service has no {@linkplain Ordered order} and one provider: two
     * plugins of different names that provide it fail the start, all such doubles named at once — give them one
     * name, as alternatives, or leave one out; where the service is meant to be replaced, the plugin that brings it
     * offers it as a {@linkplain #provideDefault default}. A plugin that provides a type again changes its own
     * answer.
     *
     * @param factory makes the service, once, on the thread that first asks for it; any other thread
     *                that asks for a service not made yet waits meanwhile; {@code null} says the service
     *                is not there after all, so {@link #find} is empty. It may ask for other
     *                services, and only builds: what works by itself begins in a hook of {@link RegistryHook#START}
     */
    <T> void provide(Class<T> type, Supplier<? extends T> factory);

    /**
     * Offers a service unless somebody provides the type otherwise, whether before or after:
     * what an area brings when nobody chose — sessions in memory until a plugin keeps them
     * elsewhere. Two defaults for one type that nobody provides fail the start.
     */
    <T> void provideDefault(Class<T> type, Supplier<? extends T> factory);

    /**
     * Which of the plugins added under one name is installed: the one of this implementation. Without it, the one
     * added alone; where that does not decide, the start fails. Given while plugins
     * are added, refused once the registry starts; the start fails where no plugin of that name and implementation
     * was added.
     */
    void preferPlugin(String name, String implementation);

    /**
     * Wraps the service of {@code type} the registry hands out, whoever provides it — {@link #provide} or
     * {@link #provideDefault}, before or after this call — so that {@link #get}, {@link #find},
     * {@link #supplier} and every factory that asks for the type get the wrapped one. The wrapper is applied
     * once, when the service is made; a service made already is made again. Several decorators of one type
     * nest in the order they are registered, the first innermost: like a service, a decorator has no
     * {@linkplain Ordered order}. Decorating a type nobody provides provides nothing.
     *
     * @param decorator takes the service as provided, or as the decorators before it wrapped it
     */
    <T> void decorate(Class<T> type, UnaryOperator<T> decorator);

    /**
     * The service of the given type.
     *
     * @throws IllegalStateException if nobody provides it, or its factory needs it itself: a wiring error of
     *         the program, not a {@code NotFoundException} of something a caller names
     */
    <T> T get(Class<T> type);

    <T> Optional<T> find(Class<T> type);

    /** Whether a service of the given type is offered, without making it: for a check before the host starts. */
    boolean provides(Class<?> type);

    /**
     * The service of the given type, looked up when it is asked for and not
     * now. For a class that is built before its service is provided, or
     * whose service may be replaced later — it takes the supplier in its
     * constructor and still never sees the registry.
     */
    <T> Supplier<T> supplier(Class<T> type);

    /**
     * The value of a setting: what the {@link SettingSource} holds under its
     * key, else under the keys it is shared with, else its default.
     *
     * @throws IllegalStateException when nothing is set and it has no
     *                               default, or what is set cannot be read
     */
    <T> T getSetting(Setting<T> setting);

    /**
     * The value of a setting as {@link #getSetting} finds it, empty where nothing is set and it has no
     * default: for a {@link Setting#whenNeeded() whenNeeded} setting whose absence has a meaning of
     * its own.
     *
     * @throws IllegalStateException when what is set cannot be read
     */
    <T> Optional<T> findSetting(Setting<T> setting);

    /**
     * A setting's value from code, ahead of every {@link SettingSource}: how a program sets what an
     * installation sets in its properties, without typing the key.
     */
    <T> void set(Setting<T> setting, T value);

    /** Every setting a plugin declared or read, in the order they came up — what there is to set. */
    List<Setting<?>> settings();

    /**
     * Adds one of many under a type, at the order it states if it is {@link Ordered}, else at
     * {@link Ordered#DEFAULT}.
     */
    default <T> void contribute(Class<T> type, T contribution) {
        contribute(type, contribution, orderOf(contribution));
    }

    /** Adds one of many under a type at {@code order}, which counts in place of one it states itself. */
    <T> void contribute(Class<T> type, T contribution, int order);

    /**
     * Everything contributed under the type, the lower {@linkplain Ordered order} first and of one
     * order the first contributed first; empty when nothing was.
     */
    <T> List<T> all(Class<T> type);

    /**
     * Before the work: may change what goes in, or stop the run. A failing hook fails the run. A hook
     * stands at the order it states if it is {@link Ordered}, else at {@link Ordered#DEFAULT}.
     */
    default <C, R> void before(HookPoint<C, R> point, BeforeHook<C, R> hook) {
        before(point, hook, orderOf(hook));
    }

    /** {@link #before(HookPoint, BeforeHook)} at {@code order}, which counts in place of one the hook states. */
    <C, R> void before(HookPoint<C, R> point, BeforeHook<C, R> hook, int order);

    /** After the work: may change what comes out. A failing hook fails the run. Ordered as before-hooks. */
    default <C, R> void after(HookPoint<C, R> point, AfterHook<C, R> hook) {
        after(point, hook, orderOf(hook));
    }

    /** {@link #after(HookPoint, AfterHook)} at {@code order}, which counts in place of one the hook states. */
    <C, R> void after(HookPoint<C, R> point, AfterHook<C, R> hook, int order);

    /** Around the work itself. A failing hook fails the run. Ordered as before-hooks. */
    default <C, R> void around(HookPoint<C, R> point, AroundHook<C, R> hook) {
        around(point, hook, orderOf(hook));
    }

    /** {@link #around(HookPoint, AroundHook)} at {@code order}, which counts in place of one the hook states. */
    <C, R> void around(HookPoint<C, R> point, AroundHook<C, R> hook, int order);

    /** Observation: told how every run of the point ended. A failing listener breaks nothing. */
    <C, R> void listen(HookPoint<C, R> point, BiConsumer<C, R> listener);

    /**
     * Runs a point around {@code work}:
     *
     * <p>"In order" is the lower {@linkplain Ordered order} first, and of
     * one order the first registered first.
     *
     * <ol>
     *   <li>the before-hooks, in order — each gets the
     *       context the one before it let pass; the first that stops ends
     *       the run with its result;</li>
     *   <li>the work, inside the around-hooks, the first in order
     *       outermost;</li>
     *   <li>the after-hooks, in reverse order — who came first before the
     *       work comes last after it, as nested calls would;</li>
     *   <li>the listeners, always, also for a run that was stopped: who
     *       keeps a record wants the refused calls in it.</li>
     * </ol>
     */
    <C, R> R run(HookPoint<C, R> point, C context, Function<C, R> work);

    /**
     * Checks that every required service and setting is there, then runs {@link RegistryHook#START}: the
     * plugins prepare, then take up their work. Once: again does nothing. A start that fails closes the
     * registry.
     *
     * @throws IllegalStateException when something is missing or a hook fails, or once the registry is closed
     */
    void start();

    /** Runs {@link RegistryHook#CLOSE}, once, whether the registry started or not; again does nothing. */
    @Override
    void close();

    private static int orderOf(Object made) {
        return made instanceof Ordered ordered ? ordered.order() : Ordered.DEFAULT;
    }
}
