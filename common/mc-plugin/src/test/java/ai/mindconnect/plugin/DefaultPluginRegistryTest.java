package ai.mindconnect.plugin;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import ai.mindconnect.plugin.hook.BeforeHook;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.plugin.hook.HookPoint;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;

/** Plugins, what they share, and the order hooks run in. */
class DefaultPluginRegistryTest {

    /** A point that upper-cases nothing by itself: text in, text out. */
    private static final HookPoint<String, String> GREET = HookPoint.of("test.greet");

    private interface Greeter {
        String greet(String name);
    }

    private interface Clock {
        long now();
    }

    /** A plugin written inline: a name and what it does when installed. */
    private static Plugin plugin(String name, Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override public String name() {
                return name;
            }

            @Override public void install(PluginRegistry registry) {
                install.accept(registry);
            }
        };
    }

    private final DefaultPluginRegistry registry = new DefaultPluginRegistry();
    private final List<String> trace = new ArrayList<>();

    private String greet(String name) {
        return registry.run(GREET, name, input -> {
            trace.add("work:" + input);
            return "Hello " + input;
        });
    }

    // ── services ────────────────────────────────────────────────────────────

    @Test
    void a_provided_service_is_built_once_and_only_when_someone_asks() {
        AtomicInteger built = new AtomicInteger();
        registry.provide(Greeter.class, () -> {
            built.incrementAndGet();
            return name -> "Hi " + name;
        });
        assertThat(built).hasValue(0);

        Greeter first = registry.get(Greeter.class);
        Greeter second = registry.get(Greeter.class);

        assertThat(first).isSameAs(second);
        assertThat(built).hasValue(1);
        assertThat(first.greet("Ada")).isEqualTo("Hi Ada");
    }

    @Test
    void two_threads_that_ask_at_the_same_time_get_the_one_service_its_slow_factory_makes() throws Exception {
        AtomicInteger built = new AtomicInteger();
        CountDownLatch making = new CountDownLatch(1);
        registry.provide(Clock.class, () -> {
            built.incrementAndGet();
            making.countDown();
            try {
                Thread.sleep(200);      // the second thread asks meanwhile
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            long now = built.get();
            return () -> now;
        });

        CompletableFuture<Clock> first = CompletableFuture.supplyAsync(() -> registry.get(Clock.class));
        making.await();
        CompletableFuture<Clock> second = CompletableFuture.supplyAsync(() -> registry.get(Clock.class));

        assertThat(second.get(10, TimeUnit.SECONDS)).isSameAs(first.get(10, TimeUnit.SECONDS));
        assertThat(built).hasValue(1);
    }

    @Test
    void a_service_that_needs_itself_is_an_error_that_names_the_way_round() {
        registry.provide(Clock.class, () -> {
            registry.get(Greeter.class);
            return () -> 1L;
        });
        registry.provide(Greeter.class, () -> {
            registry.get(Clock.class);
            return name -> name;
        });

        assertThatThrownBy(() -> registry.get(Clock.class)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Clock -> Greeter -> Clock");
    }

    /** A plugin whose start prepares {@code name} and then takes up its work, as hooks of {@link RegistryHook#START}. */
    private static Plugin starting(String name, List<String> said) {
        return plugin(name, into -> {
            into.before(RegistryHook.START, started -> {
                said.add("prepare " + name);
                return BeforeOutcome.proceed(started);
            });
            into.after(RegistryHook.START, (started, none) -> {
                said.add("work " + name);
                return none;
            });
            into.after(RegistryHook.CLOSE, (closing, none) -> {
                said.add("close " + name);
                return none;
            });
        });
    }

    @Test
    void every_plugin_prepares_before_any_takes_up_its_work_and_the_start_happens_once() {
        List<String> said = new ArrayList<>();
        registry.install(starting("a", said)).install(starting("b", said));

        registry.start();
        registry.start();

        // The after-hooks in reverse, as nested calls: who prepared first takes up its work last.
        assertThat(said).containsExactly("prepare a", "prepare b", "work b", "work a");
    }

    @Test
    void a_failing_start_closes_what_started_and_the_registry_does_not_start_again() {
        List<String> said = new ArrayList<>();
        registry.install(starting("a", said));
        registry.install(plugin("broken", into -> into.before(RegistryHook.START, started -> {
            throw new IllegalStateException("cannot prepare");
        })));
        registry.install(starting("c", said));

        assertThatThrownBy(registry::start).hasMessage("cannot prepare");

        assertThat(said).containsExactly("prepare a", "close c", "close a");
        assertThatThrownBy(registry::start).isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
        registry.close();
        assertThat(said).containsExactly("prepare a", "close c", "close a");
    }

    @Test
    void a_start_that_fails_its_checks_closes_the_registry_too() {
        List<String> said = new ArrayList<>();
        registry.install(starting("a", said));
        registry.install(new Plugin() {
            @Override public String name() {
                return "needs-a-greeter";
            }

            @Override public Set<Class<?>> requires() {
                return Set.of(Greeter.class);
            }

            @Override public void install(PluginRegistry registry) {
            }
        });

        assertThatThrownBy(registry::start).hasMessageContaining("needs-a-greeter needs Greeter");

        assertThat(said).containsExactly("close a");
    }

    @Test
    void the_install_is_observed_and_only_observed() {
        List<String> installed = new ArrayList<>();
        registry.listen(RegistryHook.INSTALL, (plugin, none) -> installed.add(plugin.name()));
        registry.listen(RegistryHook.INSTALL, (plugin, none) -> registry.provide(Clock.class, () -> () -> 12L));

        registry.install(plugin("one", r -> { })).install(plugin("two", r -> { }));
        assertThat(installed).as("added, installed once something is asked").isEmpty();

        assertThat(registry.find(Clock.class)).isEmpty();
        assertThat(installed).containsExactly("one", "two");
        assertThat(registry.find(Clock.class)).isEmpty();
        assertThatThrownBy(() -> registry.before(RegistryHook.INSTALL, plugin -> BeforeOutcome.proceed(plugin)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_plugin_looks_up_nothing_while_it_installs_but_its_settings() {
        registry.install(plugin("greeter", r -> r.provide(Greeter.class, () -> name -> "Hi " + name)));

        DefaultPluginRegistry eager = new DefaultPluginRegistry();
        eager.install(plugin("eager", r -> r.get(Greeter.class)));
        assertThatThrownBy(eager::start).isInstanceOf(IllegalStateException.class).hasMessageContaining("eager looks up Greeter");
        registry.install(plugin("lazy", r -> {
            r.setting(PERSISTENCE);
            r.provide(Clock.class, () -> () -> r.get(Greeter.class).greet("noon").length());
        }));
        assertThat(registry.get(Clock.class).now()).isEqualTo("Hi noon".length());
    }

    @Test
    void providing_a_service_again_replaces_it() {
        registry.provide(Greeter.class, () -> name -> "Hi " + name);
        registry.get(Greeter.class);

        registry.provide(Greeter.class, () -> name -> "Moin " + name);

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Moin Ada");
    }

    @Test
    void a_service_nobody_provides_is_an_error_to_get_and_empty_to_find() {
        assertThat(registry.find(Greeter.class)).isEmpty();
        assertThatThrownBy(() -> registry.get(Greeter.class))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Greeter");
    }

    @Test
    void a_supplier_finds_a_service_that_is_provided_after_it_was_handed_out() {
        Supplier<Greeter> greeter = registry.supplier(Greeter.class);

        registry.provide(Greeter.class, () -> name -> "Hi " + name);

        assertThat(greeter.get().greet("Ada")).isEqualTo("Hi Ada");
    }

    @Test
    void a_supplier_follows_a_service_that_is_replaced() {
        registry.provide(Greeter.class, () -> name -> "Hi " + name);
        Supplier<Greeter> greeter = registry.supplier(Greeter.class);
        assertThat(greeter.get().greet("Ada")).isEqualTo("Hi Ada");

        registry.provide(Greeter.class, () -> name -> "Moin " + name);

        assertThat(greeter.get().greet("Ada")).isEqualTo("Moin Ada");
    }

    // ── contributions ───────────────────────────────────────────────────────

    @Test
    void every_plugins_contribution_is_kept_in_the_order_contributed() {
        registry.install(plugin("first", r -> r.contribute(Greeter.class, name -> "Hi " + name)));
        registry.install(plugin("second", r -> r.contribute(Greeter.class, name -> "Moin " + name)));

        assertThat(registry.all(Greeter.class)).extracting(greeter -> greeter.greet("Ada"))
                .containsExactly("Hi Ada", "Moin Ada");
    }

    @Test
    void a_type_nobody_contributed_to_has_no_contributions() {
        assertThat(registry.all(Greeter.class)).isEmpty();
    }

    @Test
    void contributions_and_the_service_of_a_type_are_kept_apart() {
        registry.provide(Greeter.class, () -> name -> "the one " + name);
        registry.contribute(Greeter.class, name -> "one of many " + name);

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("the one Ada");
        assertThat(registry.all(Greeter.class)).hasSize(1);
    }

    // ── hooks ───────────────────────────────────────────────────────────────

    @Test
    void a_point_without_hooks_just_does_its_work() {
        assertThat(greet("Ada")).isEqualTo("Hello Ada");
    }

    @Test
    void a_before_hook_changes_what_goes_into_the_work() {
        registry.before(GREET, name -> BeforeOutcome.proceed(name.toUpperCase()));

        assertThat(greet("Ada")).isEqualTo("Hello ADA");
    }

    @Test
    void a_before_hook_that_stops_ends_the_run_and_the_work_never_happens() {
        registry.before(GREET, name -> BeforeOutcome.stop("Not you, " + name));
        registry.before(GREET, name -> {
            trace.add("second before");
            return BeforeOutcome.proceed(name);
        });

        assertThat(greet("Ada")).isEqualTo("Not you, Ada");
        assertThat(trace).isEmpty();
    }

    @Test
    void before_hooks_run_in_the_order_registered_each_on_what_the_one_before_let_pass() {
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "1"));
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "2"));

        assertThat(greet("Ada")).isEqualTo("Hello Ada12");
    }

    @Test
    void an_after_hook_changes_what_comes_out() {
        registry.after(GREET, (name, greeting) -> greeting + "!");

        assertThat(greet("Ada")).isEqualTo("Hello Ada!");
    }

    @Test
    void after_hooks_run_in_reverse_order_so_who_came_first_before_comes_last_after() {
        registry.after(GREET, (name, greeting) -> greeting + " [first]");
        registry.after(GREET, (name, greeting) -> greeting + " [second]");

        assertThat(greet("Ada")).isEqualTo("Hello Ada [second] [first]");
    }

    @Test
    void an_after_hook_is_not_called_for_a_run_that_was_stopped() {
        registry.before(GREET, name -> BeforeOutcome.stop("Not you"));
        registry.after(GREET, (name, greeting) -> greeting + "!");

        assertThat(greet("Ada")).isEqualTo("Not you");
    }

    @Test
    void an_after_hook_sees_the_context_as_the_before_hooks_left_it() {
        registry.before(GREET, name -> BeforeOutcome.proceed(name.toUpperCase()));
        registry.after(GREET, (name, greeting) -> greeting + " (for " + name + ")");

        assertThat(greet("Ada")).isEqualTo("Hello ADA (for ADA)");
    }

    @Test
    void an_around_hook_wraps_the_work_and_not_the_hooks_before_and_after_it() {
        registry.before(GREET, name -> {
            trace.add("before");
            return BeforeOutcome.proceed(name);
        });
        registry.around(GREET, (name, next) -> {
            trace.add("around in");
            String greeting = next.apply(name);
            trace.add("around out");
            return greeting;
        });
        registry.after(GREET, (name, greeting) -> {
            trace.add("after");
            return greeting;
        });

        greet("Ada");

        assertThat(trace).containsExactly("before", "around in", "work:Ada", "around out", "after");
    }

    @Test
    void around_hooks_nest_with_the_first_registered_outermost() {
        registry.around(GREET, (name, next) -> "[" + next.apply(name) + "]");
        registry.around(GREET, (name, next) -> "(" + next.apply(name) + ")");

        assertThat(greet("Ada")).isEqualTo("[(Hello Ada)]");
    }

    @Test
    void an_around_hook_that_does_not_call_on_replaces_the_work() {
        registry.around(GREET, (name, next) -> "cached greeting");

        assertThat(greet("Ada")).isEqualTo("cached greeting");
        assertThat(trace).isEmpty();
    }

    @Test
    void an_around_hook_can_do_the_work_again() {
        registry.around(GREET, (name, next) -> {
            next.apply(name);
            return next.apply(name);
        });

        greet("Ada");

        assertThat(trace).containsExactly("work:Ada", "work:Ada");
    }

    @Test
    void a_listener_is_told_how_the_run_ended() {
        registry.after(GREET, (name, greeting) -> greeting + "!");
        registry.listen(GREET, (name, greeting) -> trace.add(name + " -> " + greeting));

        greet("Ada");

        assertThat(trace).containsExactly("work:Ada", "Ada -> Hello Ada!");
    }

    @Test
    void a_listener_is_also_told_of_a_run_that_was_stopped() {
        registry.before(GREET, name -> BeforeOutcome.stop("Not you"));
        registry.listen(GREET, (name, greeting) -> trace.add(name + " -> " + greeting));

        greet("Ada");

        assertThat(trace).containsExactly("Ada -> Not you");
    }

    @Test
    void a_failing_listener_breaks_neither_the_run_nor_the_listeners_after_it() {
        registry.listen(GREET, (name, greeting) -> {
            throw new IllegalStateException("log is full");
        });
        registry.listen(GREET, (name, greeting) -> trace.add("second listener"));

        assertThat(greet("Ada")).isEqualTo("Hello Ada");
        assertThat(trace).containsExactly("work:Ada", "second listener");
    }

    @Test
    void a_failing_hook_fails_the_run() {
        registry.before(GREET, name -> {
            throw new IllegalStateException("policy is down");
        });

        assertThatThrownBy(() -> greet("Ada")).isInstanceOf(IllegalStateException.class).hasMessage("policy is down");
    }

    @Test
    void hooks_of_one_point_do_not_run_at_another() {
        HookPoint<String, String> other = HookPoint.of("test.other");
        registry.before(other, name -> BeforeOutcome.stop("wrong point"));

        assertThat(greet("Ada")).isEqualTo("Hello Ada");
    }

    // ── plugins and lifecycle ───────────────────────────────────────────────

    @Test
    void installing_a_plugin_lets_it_provide_and_hook() {
        registry.install(plugin("polite", r -> {
            r.provide(Greeter.class, () -> name -> "Good day, " + name);
            r.after(GREET, (name, greeting) -> greeting + ", pleased to meet you");
        }));

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Good day, Ada");
        assertThat(greet("Ada")).isEqualTo("Hello Ada, pleased to meet you");
    }

    @Test
    void starting_fails_and_names_every_service_a_plugin_requires_and_nobody_provides() {
        registry.install(new Plugin() {
            @Override public String name() {
                return "greeting";
            }

            @Override public Set<Class<?>> requires() {
                return Set.of(Greeter.class, Clock.class);
            }

            @Override public void install(PluginRegistry registry) {
            }
        });

        assertThatThrownBy(registry::start).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("greeting needs Greeter").hasMessageContaining("greeting needs Clock");
    }

    @Test
    void a_required_service_may_be_provided_by_a_plugin_installed_later() {
        List<String> started = new ArrayList<>();
        registry.install(new Plugin() {
            @Override public String name() {
                return "greeting";
            }

            @Override public Set<Class<?>> requires() {
                return Set.of(Greeter.class);
            }

            @Override public void install(PluginRegistry registry) {
                registry.before(RegistryHook.START, start -> {
                    started.add("greeting");
                    return BeforeOutcome.proceed(start);
                });
            }
        });
        registry.install(plugin("greeter", r -> r.provide(Greeter.class, () -> name -> "Hi " + name)));

        registry.start();

        assertThat(started).containsExactly("greeting");
    }

    @Test
    void plugins_close_in_reverse_of_the_order_installed_once() {
        List<String> said = new ArrayList<>();
        registry.install(starting("one", said)).install(starting("two", said));

        registry.start();
        registry.close();
        registry.close();

        assertThat(said).containsExactly("prepare one", "prepare two", "work two", "work one", "close two", "close one");
    }

    @Test
    void a_plugin_that_fails_to_close_does_not_keep_the_others_open() {
        List<String> closed = new ArrayList<>();
        registry.install(plugin("tidy", into -> into.after(RegistryHook.CLOSE, (closing, none) -> {
            closed.add("tidy");
            return none;
        })));
        registry.install(plugin("stuck", into -> into.after(RegistryHook.CLOSE, (closing, none) -> {
            throw new IllegalStateException("cannot close");
        })));

        registry.close();

        assertThat(closed).containsExactly("tidy");
    }

    @Test
    void a_plugin_cannot_be_installed_once_the_registry_has_started() {
        registry.start();

        assertThatThrownBy(() -> registry.install(plugin("late", r -> { })))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("late");
    }

    // ── settings ────────────────────────────────────────────────────────────

    private static final Setting<String> PERSISTENCE =
            Setting.text("persistence", "where the installation keeps things").defaultsTo("memory");
    private static final Setting<String> SKILL_PERSISTENCE =
            Setting.text("skills.persistence", "where skills are kept").sharedWith("persistence")
                    .defaultsTo("memory");

    /** A plugin that declares settings and does nothing else. */
    private static Plugin declaring(String name, Setting<?>... settings) {
        return new Plugin() {
            @Override public String name() {
                return name;
            }

            @Override public List<Setting<?>> settings() {
                return List.of(settings);
            }

            @Override public void install(PluginRegistry registry) {
            }
        };
    }

    private void set(Map<String, String> settings) {
        registry.provide(SettingSource.class, () -> SettingSource.of(settings));
    }

    @Test
    void a_setting_nobody_set_has_its_default_also_when_the_host_brought_no_settings() {
        assertThat(registry.setting(PERSISTENCE)).isEqualTo("memory");
    }

    @Test
    void a_setting_is_read_as_what_it_is() {
        set(Map.of("timeout", " 30 ", "strict", "TRUE", "data", "/var/data"));

        assertThat(registry.setting(Setting.number("timeout", ""))).isEqualTo(30);
        assertThat(registry.setting(Setting.flag("strict", ""))).isTrue();
        assertThat(registry.setting(Setting.path("data", ""))).isEqualTo(Path.of("/var/data"));
    }

    @Test
    void a_duration_is_read_as_written_in_properties_or_in_iso_form() {
        set(Map.of("limit", "10m", "wait", "PT0S"));

        assertThat(registry.setting(Setting.duration("limit", ""))).isEqualTo(Duration.ofMinutes(10));
        assertThat(registry.setting(Setting.duration("wait", ""))).isEqualTo(Duration.ZERO);
    }

    @Test
    void a_duration_without_a_unit_is_milliseconds_as_spring_reads_it() {
        set(Map.of("retention", "0", "limit", "-1", "keep", "-1h"));

        assertThat(registry.setting(Setting.duration("retention", ""))).isEqualTo(Duration.ZERO);
        assertThat(registry.setting(Setting.duration("limit", ""))).isEqualTo(Duration.ofMillis(-1));
        assertThat(registry.setting(Setting.duration("keep", ""))).isEqualTo(Duration.ofHours(-1));
    }

    @Test
    void a_setting_shared_with_another_takes_its_own_value_then_the_shared_one_then_its_default() {
        assertThat(registry.setting(SKILL_PERSISTENCE)).isEqualTo("memory");

        set(Map.of("persistence", "postgres"));
        assertThat(registry.setting(SKILL_PERSISTENCE)).isEqualTo("postgres");

        set(Map.of("persistence", "postgres", "skills.persistence", "file"));
        assertThat(registry.setting(SKILL_PERSISTENCE)).isEqualTo("file");
    }

    @Test
    void starting_fails_and_names_every_setting_that_is_required_and_not_set_or_cannot_be_read() {
        set(Map.of("timeout", "soon"));
        registry.install(declaring("mail", Setting.text("mail.host", "the server mail is sent through")));
        registry.install(declaring("steps", Setting.number("timeout", "seconds a step may take").defaultsTo(60),
                PERSISTENCE));

        assertThatThrownBy(registry::start).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mail: Setting mail.host is not set (the server mail is sent through)")
                .hasMessageContaining("steps: Setting timeout is 'soon': not a whole number");
    }

    @Test
    void a_setting_only_one_case_needs_is_not_asked_for_at_the_start_and_is_an_error_where_it_is_read() {
        Setting<Path> dataDir = Setting.path("data.dir", "where files are kept").whenNeeded();
        registry.install(declaring("files", dataDir));

        registry.start();

        assertThatThrownBy(() -> registry.setting(dataDir)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Setting data.dir is not set (where files are kept)");
    }

    @Test
    void a_switch_set_to_neither_true_nor_false_is_refused_rather_than_read_as_off() {
        set(Map.of("strict", "yes"));

        assertThatThrownBy(() -> registry.setting(Setting.flag("strict", "")))
                .hasMessageContaining("Setting strict is 'yes': neither true nor false");
    }

    @Test
    void a_key_no_plugin_declared_does_not_keep_the_host_from_starting() {
        set(Map.of("persistance", "postgres"));
        registry.install(declaring("store", PERSISTENCE));

        registry.start();

        assertThat(registry.setting(PERSISTENCE)).isEqualTo("memory");
    }

    @Test
    void the_registry_knows_every_setting_a_plugin_declared_or_read() {
        registry.install(declaring("store", PERSISTENCE));
        registry.setting(SKILL_PERSISTENCE);

        assertThat(registry.settings()).extracting(Setting::key)
                .containsExactly("persistence", "skills.persistence");
    }

    @Test
    void a_default_gives_way_to_a_service_provided_after_it() {
        registry.install(plugin("core", r -> r.provideDefault(Greeter.class, () -> name -> "Hi " + name)));
        registry.install(plugin("store", r -> r.provide(Greeter.class, () -> name -> "Moin " + name)));

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Moin Ada");
    }

    @Test
    void a_default_gives_way_to_a_service_provided_before_it() {
        registry.install(plugin("store", r -> r.provide(Greeter.class, () -> name -> "Moin " + name)));
        registry.install(plugin("core", r -> r.provideDefault(Greeter.class, () -> name -> "Hi " + name)));

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Moin Ada");
    }

    @Test
    void two_defaults_nobody_provides_over_fail_the_start_and_alone_one_is_the_service() {
        registry.install(plugin("core", r -> r.provideDefault(Greeter.class, () -> name -> "Hi " + name)));
        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Hi Ada");
        registry.install(plugin("other", r -> r.provideDefault(Greeter.class, () -> name -> "Moin " + name)));

        assertThatThrownBy(registry::start).hasMessage("Greeter is provided twice: by core and by other. "
                + "Give them one name, as alternatives of each other, or leave one out.");
    }

    // ── who wins where two plugins provide one service ──────────────────────

    /** A plugin of a class of its own, as {@code prefer} names it. */
    private static class Hello implements Plugin {
        private final String greeting;

        Hello(String greeting) {
            this.greeting = greeting;
        }

        @Override public String name() {
            return getClass().getSimpleName().toLowerCase();
        }

        @Override public void install(PluginRegistry registry) {
            registry.provide(Greeter.class, () -> name -> greeting + " " + name);
        }
    }

    private static final class Moin extends Hello {
        Moin() {
            super("Moin");
        }
    }

    private static final class Hi extends Hello {
        Hi() {
            super("Hi");
        }
    }

    @Test
    void what_the_host_adds_wins_over_what_the_runtime_brings_in_either_order() {
        registry.installBuiltIn(new Hi());
        registry.install(new Moin());
        DefaultPluginRegistry hostFirst = new DefaultPluginRegistry();
        hostFirst.install(new Moin());
        hostFirst.installBuiltIn(new Hi());

        registry.start();
        hostFirst.start();

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Moin Ada");
        assertThat(hostFirst.get(Greeter.class).greet("Ada")).isEqualTo("Moin Ada");
    }

    @Test
    void a_plugin_one_of_the_runtime_installs_inside_its_own_is_the_runtimes_too() {
        registry.installBuiltIn(plugin("outer", r -> r.install(new Hi())));
        registry.install(new Moin());

        registry.start();

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Moin Ada");
    }

    @Test
    void two_of_the_runtime_or_two_of_the_host_fail_the_start_naming_both() {
        registry.installBuiltIn(new Hi());
        registry.installBuiltIn(new Moin());
        DefaultPluginRegistry hosts = new DefaultPluginRegistry();
        hosts.install(new Hi());
        hosts.install(new Moin());

        assertThatThrownBy(registry::start).hasMessage("Greeter is provided twice: by hi and by moin. "
                + "Give them one name, as alternatives of each other, or leave one out.");
        assertThatThrownBy(hosts::start).hasMessageContaining("Greeter is provided twice: by hi and by moin.");
    }

    @Test
    void every_double_is_named_at_once() {
        registry.install(new Hi());
        registry.install(new Moin());
        registry.install(plugin("clock-a", r -> r.provide(Clock.class, () -> () -> 1)));
        registry.install(plugin("clock-b", r -> r.provide(Clock.class, () -> () -> 2)));

        assertThatThrownBy(registry::start).hasMessageContaining("Greeter is provided twice")
                .hasMessageContaining("Clock is provided twice: by clock-a and by clock-b.");
    }

    // ── alternatives: one name, several implementations ─────────────────────

    /** A plugin of the name "greeter" in one implementation, which provides, hooks and declares a setting. */
    private static Plugin greeter(String implementation, List<String> installed) {
        return new Plugin() {
            @Override public String name() {
                return "greeter";
            }

            @Override public String implementation() {
                return implementation;
            }

            @Override public List<Setting<?>> settings() {
                return List.of(Setting.text("greeter." + implementation + ".style", "how it greets").defaultsTo("plain"));
            }

            @Override public void install(PluginRegistry registry) {
                installed.add(implementation);
                registry.provide(Greeter.class, () -> name -> implementation + " " + name);
                registry.before(GREET, input -> BeforeOutcome.proceed(input + "@" + implementation));
            }
        };
    }

    @Test
    void of_one_name_added_once_that_one_is_installed() {
        List<String> installed = new ArrayList<>();
        registry.installBuiltIn(greeter("file", installed));

        registry.start();

        assertThat(installed).containsExactly("file");
    }

    @Test
    void the_hosts_alternative_is_installed_in_place_of_the_runtimes_whatever_the_order() {
        List<String> installed = new ArrayList<>();
        registry.installBuiltIn(greeter("file", installed));
        registry.install(greeter("acme", installed));
        DefaultPluginRegistry hostFirst = new DefaultPluginRegistry();
        hostFirst.install(greeter("acme", installed));
        hostFirst.installBuiltIn(greeter("file", installed));

        registry.start();
        hostFirst.start();

        assertThat(installed).containsExactly("acme", "acme");
        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("acme Ada");
    }

    @Test
    void the_alternative_left_out_brings_no_service_hook_or_setting() {
        List<String> installed = new ArrayList<>();
        registry.installBuiltIn(greeter("file", installed));
        registry.installBuiltIn(greeter("postgres", installed));
        registry.preferPlugin("greeter", "postgres");

        registry.start();

        assertThat(installed).containsExactly("postgres");
        assertThat(greet("Ada")).isEqualTo("Hello Ada@postgres");
        assertThat(registry.settings()).extracting(Setting::key).contains("greeter.postgres.style")
                .doesNotContain("greeter.file.style");
    }

    @Test
    void the_preferred_alternative_wins_also_over_the_hosts() {
        List<String> installed = new ArrayList<>();
        registry.preferPlugin("greeter", "file");
        registry.installBuiltIn(greeter("file", installed));
        registry.install(greeter("acme", installed));

        registry.start();

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("file Ada");
    }

    @Test
    void alternatives_nothing_decides_fail_the_start_naming_both() {
        registry.installBuiltIn(greeter("file", new ArrayList<>()));
        registry.installBuiltIn(greeter("postgres", new ArrayList<>()));
        DefaultPluginRegistry hosts = new DefaultPluginRegistry();
        hosts.install(greeter("file", new ArrayList<>()));
        hosts.install(greeter("acme", new ArrayList<>()));

        assertThatThrownBy(registry::start).hasMessage("Plugin greeter comes as file and as postgres. "
                + "Choose one with preferPlugin(\"greeter\", \"postgres\"), or leave one out.");
        assertThatThrownBy(hosts::start).hasMessageContaining("Plugin greeter comes as file and as acme.");
    }

    @Test
    void preferring_an_alternative_nobody_added_fails_the_start() {
        registry.preferPlugin("greeter", "acme");
        registry.install(greeter("file", new ArrayList<>()));

        assertThatThrownBy(registry::start).hasMessage("preferPlugin(\"greeter\", \"acme\") names no plugin added");
    }

    @Test
    void a_plugin_added_twice_or_twice_in_one_implementation_is_installed_once() {
        List<String> installed = new ArrayList<>();
        Plugin file = greeter("file", installed);
        registry.install(file);
        registry.install(file);
        registry.installBuiltIn(greeter("file", installed));

        registry.start();

        assertThat(installed).containsExactly("file");
    }

    @Test
    void the_chosen_alternative_that_misses_a_service_fails_as_any_plugin_does() {
        registry.install(new Plugin() {
            @Override public String name() {
                return "greeter";
            }

            @Override public String implementation() {
                return "needy";
            }

            @Override public Set<Class<?>> requires() {
                return Set.of(Clock.class);
            }

            @Override public void install(PluginRegistry r) {
            }
        });
        registry.installBuiltIn(greeter("file", new ArrayList<>()));

        assertThatThrownBy(registry::start).hasMessageContaining("greeter needs Clock");
    }

    @Test
    void a_service_a_plugin_requires_is_there_when_a_default_offers_it() {
        registry.install(plugin("core", r -> r.provideDefault(Greeter.class, () -> name -> "Hi " + name)));
        registry.install(new Plugin() {
            @Override
            public String name() {
                return "needy";
            }

            @Override
            public Set<Class<?>> requires() {
                return Set.of(Greeter.class);
            }

            @Override
            public void install(PluginRegistry r) {
            }
        });

        registry.start();

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Hi Ada");
    }

    @Test
    void a_value_set_in_code_comes_before_what_a_source_holds() {
        set(Map.of("persistence", "file"));
        registry.install(declaring("store", PERSISTENCE));

        registry.set(PERSISTENCE, "postgres");

        assertThat(registry.setting(PERSISTENCE)).isEqualTo("postgres");
    }

    @Test
    void hook_plugins_at_one_point_are_each_installed_and_each_runs() {
        registry.install(Plugin.before(GREET, name -> BeforeOutcome.proceed(name.trim())));
        registry.install(Plugin.around(GREET, (name, next) -> "[" + next.apply(name) + "]"));
        registry.install(Plugin.around(GREET, (name, next) -> next.apply(name) + "?"));
        registry.install(Plugin.after(GREET, (name, result) -> result + "!"));

        assertThat(greet(" Ada ")).isEqualTo("[Hello Ada?]!");
    }

    // ── order ───────────────────────────────────────────────────────────────

    /** A greeter that states its order itself, as a class can and a lambda cannot. */
    private record OrderedGreeter(String word, int order) implements Greeter, Ordered {
        @Override public String greet(String name) {
            return word + " " + name;
        }
    }

    private List<String> greetings() {
        return registry.all(Greeter.class).stream().map(greeter -> greeter.greet("Ada")).toList();
    }

    @Test
    void a_contribution_given_an_order_stands_by_it_and_one_without_stands_at_the_default() {
        registry.contribute(Greeter.class, name -> "Hi " + name);
        registry.contribute(Greeter.class, name -> "Last " + name, Ordered.LAST);
        registry.contribute(Greeter.class, name -> "First " + name, Ordered.FIRST);
        registry.contribute(Greeter.class, name -> "Before first " + name, Ordered.FIRST - 1);

        assertThat(greetings()).containsExactly("Before first Ada", "First Ada", "Hi Ada", "Last Ada");
    }

    @Test
    void contributions_of_one_order_keep_the_order_contributed() {
        registry.contribute(Greeter.class, name -> "a " + name, 5);
        registry.contribute(Greeter.class, name -> "b " + name);
        registry.contribute(Greeter.class, name -> "c " + name, 5);
        registry.contribute(Greeter.class, name -> "d " + name, Ordered.DEFAULT);

        assertThat(greetings()).containsExactly("b Ada", "d Ada", "a Ada", "c Ada");
    }

    @Test
    void a_contribution_that_is_ordered_stands_at_its_own_order_unless_one_is_given() {
        registry.contribute(Greeter.class, name -> "Hi " + name);
        registry.contribute(Greeter.class, new OrderedGreeter("Own first", Ordered.FIRST));
        registry.contribute(Greeter.class, new OrderedGreeter("Given last", Ordered.FIRST), Ordered.LAST);

        assertThat(greetings()).containsExactly("Own first Ada", "Hi Ada", "Given last Ada");
    }

    @Test
    void a_plugin_installed_later_comes_first_with_a_lower_order() {
        registry.install(plugin("settings-file", r -> r.contribute(Greeter.class, name -> "Hi " + name)));
        registry.install(plugin("company", r -> r.contribute(Greeter.class, name -> "Company " + name, Ordered.FIRST)));

        assertThat(greetings()).containsExactly("Company Ada", "Hi Ada");
    }

    @Test
    void a_service_has_no_order_the_later_provide_replaces_the_earlier() {
        registry.provide(Greeter.class, () -> new OrderedGreeter("Early", Ordered.LAST));
        registry.provide(Greeter.class, () -> new OrderedGreeter("Late", Ordered.FIRST));

        assertThat(registry.get(Greeter.class).greet("Ada")).isEqualTo("Late Ada");
        assertThat(registry.all(Greeter.class)).isEmpty();
    }

    @Test
    void before_hooks_run_by_order_and_of_one_order_as_registered() {
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "1"));
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "L"), Ordered.LAST);
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "2"));
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "F"), Ordered.FIRST);

        assertThat(greet("Ada")).isEqualTo("Hello AdaF12L");
    }

    @Test
    void after_hooks_run_in_reverse_of_the_before_order_so_the_first_before_is_the_last_after() {
        registry.after(GREET, (name, greeting) -> greeting + " [1]");
        registry.after(GREET, (name, greeting) -> greeting + " [L]", Ordered.LAST);
        registry.after(GREET, (name, greeting) -> greeting + " [2]");
        registry.after(GREET, (name, greeting) -> greeting + " [F]", Ordered.FIRST);

        assertThat(greet("Ada")).isEqualTo("Hello Ada [L] [2] [1] [F]");
    }

    @Test
    void around_hooks_nest_with_the_first_in_order_outermost() {
        registry.around(GREET, (name, next) -> "(" + next.apply(name) + ")");
        registry.around(GREET, (name, next) -> "<" + next.apply(name) + ">", Ordered.LAST);
        registry.around(GREET, (name, next) -> "[" + next.apply(name) + "]", Ordered.FIRST);

        assertThat(greet("Ada")).isEqualTo("[(<Hello Ada>)]");
    }

    @Test
    void a_hook_that_is_ordered_stands_at_its_own_order() {
        final class Shout implements BeforeHook<String, String>, Ordered {
            @Override public BeforeOutcome<String, String> before(String name) {
                return BeforeOutcome.proceed(name.toUpperCase());
            }

            @Override public int order() {
                return Ordered.FIRST;
            }
        }
        registry.before(GREET, name -> BeforeOutcome.proceed(name + "!"));
        registry.before(GREET, new Shout());

        assertThat(greet("ada")).isEqualTo("Hello ADA!");
    }

    @Test
    void a_hook_plugin_installed_later_runs_first_with_a_lower_order() {
        registry.install(Plugin.before(GREET, name -> BeforeOutcome.proceed(name + "-early")));
        registry.install(Plugin.before(GREET, name -> BeforeOutcome.proceed(name + "-company"), Ordered.FIRST));
        registry.install(Plugin.after(GREET, (name, result) -> result + " [early]"));
        registry.install(Plugin.after(GREET, (name, result) -> result + " [company]", Ordered.FIRST));
        registry.install(Plugin.around(GREET, (name, next) -> "(" + next.apply(name) + ")"));
        registry.install(Plugin.around(GREET, (name, next) -> "[" + next.apply(name) + "]", Ordered.FIRST));

        assertThat(greet("Ada")).isEqualTo("[(Hello Ada-company-early)] [early] [company]");
    }
}
