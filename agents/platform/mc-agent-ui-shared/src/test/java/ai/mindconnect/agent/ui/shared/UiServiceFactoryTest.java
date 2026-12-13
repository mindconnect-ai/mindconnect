package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** UI services on any host: a parameter comes from the values, a built service, the registry, else the host. */
class UiServiceFactoryTest {

    public interface Store {
        String name();
    }

    public interface Mailer {
    }

    public static class Overview {
        public Overview(Store store) {
            this.store = store;
        }

        final Store store;
    }

    public static class Screen {
        public Screen(Overview overview, Store store, Clock clock) {
            this.overview = overview;
            this.store = store;
            this.clock = clock;
        }

        final Overview overview;
        final Store store;
        final Clock clock;
    }

    public static class Optionals {
        public Optionals(Optional<Mailer> mailer, Supplier<Optional<Store>> store, Supplier<Optional<Overview>> overview) {
            this.mailer = mailer;
            this.store = store;
            this.overview = overview;
        }

        final Optional<Mailer> mailer;
        final Supplier<Optional<Store>> store;
        final Supplier<Optional<Overview>> overview;
    }

    public static class Hen {
        public Hen(Egg egg) {
        }
    }

    public static class Egg {
        public Egg(Hen hen) {
        }
    }

    public static class NeedsMailer {
        public NeedsMailer(Mailer mailer) {
        }
    }

    public static class Doors {
        public Doors(LlmConfigService llmConfigService, Optional<WorkflowDataRepository> workflowDataRepository) {
            this.llmConfigService = llmConfigService;
            this.workflowDataRepository = workflowDataRepository;
        }

        final LlmConfigService llmConfigService;
        final Optional<WorkflowDataRepository> workflowDataRepository;
    }

    public static class NeedsFlag {
        public NeedsFlag(boolean flag) {
        }
    }

    private static final Store REGISTERED = () -> "registry";
    private static final Store HOSTED = () -> "host";

    private final PluginRegistry registry = new DefaultPluginRegistry();

    private UiServiceFactory factory(Map<Class<?>, Object> values, Map<Class<?>, Object> host) {
        return new UiServiceFactory(List.of(UiServiceFactory.class.getPackageName()), values, registry,
                type -> Optional.ofNullable(host.get(type)));
    }

    @Test
    void a_parameter_is_taken_from_the_registry_before_the_host() {
        registry.provide(Store.class, () -> REGISTERED);

        Screen screen = factory(Map.of(Clock.class, Clock.systemUTC()), Map.of(Store.class, HOSTED)).get(Screen.class);

        assertThat(screen.store.name()).isEqualTo("registry");
    }

    @Test
    void a_value_of_the_host_comes_before_the_registry() {
        registry.provide(Store.class, () -> REGISTERED);
        Store given = () -> "value";

        Screen screen = factory(Map.of(Clock.class, Clock.systemUTC(), Store.class, given), Map.of()).get(Screen.class);

        assertThat(screen.store).isSameAs(given);
    }

    @Test
    void the_host_answers_what_the_registry_does_not_have() {
        Screen screen = factory(Map.of(Clock.class, Clock.systemUTC()), Map.of(Store.class, HOSTED)).get(Screen.class);

        assertThat(screen.store.name()).isEqualTo("host");
    }

    @Test
    void a_ui_service_another_needs_is_built_once_and_shared() {
        UiServiceFactory factory = factory(Map.of(Clock.class, Clock.systemUTC()), Map.of(Store.class, HOSTED));

        Screen screen = factory.get(Screen.class);

        assertThat(screen.overview).isSameAs(factory.get(Overview.class));
        assertThat(factory.get(Screen.class)).isSameAs(screen);
    }

    @Test
    void an_optional_parameter_is_empty_when_nobody_has_it_and_a_supplier_looks_again_at_each_use() {
        Optionals built = factory(Map.of(), Map.of()).get(Optionals.class);

        assertThat(built.mailer).isEmpty();
        assertThat(built.store.get()).isEmpty();
        registry.provide(Store.class, () -> REGISTERED);
        assertThat(built.store.get()).containsSame(REGISTERED);
        assertThat(built.overview.get()).get().extracting(overview -> overview.store).isSameAs(REGISTERED);
    }

    @Test
    void a_cycle_fails_naming_the_services_in_it() {
        assertThatThrownBy(() -> factory(Map.of(), Map.of()).get(Hen.class))
                .hasMessageContaining("cycle").hasMessageContaining("Hen -> Egg -> Hen");
    }

    @Test
    void a_missing_required_parameter_fails_naming_the_service_and_the_parameter() {
        assertThatThrownBy(() -> factory(Map.of(), Map.of()).get(NeedsMailer.class))
                .hasMessageContaining(NeedsMailer.class.getName()).hasMessageContaining("'mailer'")
                .hasMessageContaining(Mailer.class.getName());
    }

    @Test
    void a_parameter_whose_type_says_nothing_is_refused_rather_than_guessed() {
        assertThatThrownBy(() -> factory(Map.of(), Map.of()).get(NeedsFlag.class))
                .hasMessageContaining(NeedsFlag.class.getName()).hasMessageContaining("'flag'");
    }

    @Test
    void the_llm_configs_and_workflows_come_from_the_host_never_from_the_registry() {
        LlmConfigService unfiltered = stub(LlmConfigService.class);
        WorkflowDataRepository unfilteredWorkflows = stub(WorkflowDataRepository.class);
        registry.provide(LlmConfigService.class, () -> unfiltered);
        registry.provide(WorkflowDataRepository.class, () -> unfilteredWorkflows);
        LlmConfigService door = stub(LlmConfigService.class);
        WorkflowDataRepository workflowDoor = stub(WorkflowDataRepository.class);

        Doors built = factory(Map.of(LlmConfigService.class, unfiltered), Map.of(LlmConfigService.class, door,
                WorkflowDataRepository.class, workflowDoor)).get(Doors.class);

        assertThat(built.llmConfigService).isSameAs(door);
        assertThat(built.workflowDataRepository).containsSame(workflowDoor);
    }

    @Test
    void a_host_without_the_doors_fails_rather_than_handing_out_the_registrys() {
        registry.provide(LlmConfigService.class, () -> stub(LlmConfigService.class));
        registry.provide(WorkflowDataRepository.class, () -> stub(WorkflowDataRepository.class));

        assertThatThrownBy(() -> factory(Map.of(), Map.of(LlmConfigService.class, stub(LlmConfigService.class)))
                .get(Doors.class)).hasMessageContaining(WorkflowDataRepository.class.getName());
    }

    @Test
    void made_of_values_alone_it_takes_the_parameters_and_the_doors_from_the_values_and_nothing_from_a_registry() {
        registry.provide(Mailer.class, () -> new Mailer() { });
        LlmConfigService door = stub(LlmConfigService.class);
        WorkflowDataRepository workflowDoor = stub(WorkflowDataRepository.class);
        UiServiceFactory factory = UiServiceFactory.of(List.of(UiServiceFactory.class.getPackageName()),
                Map.of(Clock.class, Clock.systemUTC(), Store.class, HOSTED, LlmConfigService.class, door,
                        WorkflowDataRepository.class, workflowDoor));

        assertThat(factory.get(Screen.class).store).isSameAs(HOSTED);
        assertThat(factory.get(Doors.class).llmConfigService).isSameAs(door);
        assertThat(factory.get(Optionals.class).mailer).isEmpty();
    }

    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) ->
                method.getName().equals("equals") ? proxy == args[0] : method.getName().equals("hashCode")
                        ? System.identityHashCode(proxy) : null));
    }
}
