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
 */
public interface PluginRegistry extends AutoCloseable {

    /**
     * Installs the plugin, inside {@link RegistryHook#INSTALL}: what it registers counts from now on; it may
     * read settings, and looks up no service while it installs.
     *
     * @throws IllegalStateException once the registry starts
     */
    PluginRegistry install(Plugin plugin);

    /** The installed plugin of the given class. */
    <P extends Plugin> P plugin(Class<P> type);

    /**
     * Offers a service as a lazy singleton; providing a type again replaces it. A service has no
     * {@linkplain Ordered order}: the later provide wins, whatever the factory or service states.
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
     * elsewhere. Of two defaults for one type the first stays.
     */
    <T> void provideDefault(Class<T> type, Supplier<? extends T> factory);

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

    /** The service of the given type; missing is an error, and so is one whose factory needs it itself. */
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
    <T> T setting(Setting<T> setting);

    /**
     * The value of a setting as {@link #setting} finds it, empty where nothing is set and it has no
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
