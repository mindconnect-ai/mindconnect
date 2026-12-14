package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.namespace.access.check.AccessCheckedLlmConfigRepository;
import ai.mindconnect.namespace.access.check.AccessCheckedLlmPriceRepository;
import ai.mindconnect.namespace.access.check.AccessCheckedWorkflowRepository;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * A runtime built without Spring hands out LLM configs, their prices and workflow definitions checked by the
 * installation's real access policy, whoever asks the registry: a namespace's admin writes them, a plain user of
 * the namespace does not — though they still read them, a granted config included — and the system, which
 * seeding and start-up run as, writes them in any scope.
 */
class LlmAndWorkflowWriteAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");

    @TempDir
    Path dir;

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private LocalManagementRuntime runtime;
    private ThreadBoundScopeSupplier scope;
    private LlmConfigService configs;
    private LlmConfigRepository configStore;
    private LlmPriceService prices;
    private LlmPriceRepository priceStore;
    private WorkflowDataRepository workflows;

    @BeforeEach
    void setUp() {
        runtime = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir)
                .modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .plugin(new LlmConfigPlugin(), new WorkflowRepositoryPlugin()).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(BOB).email(), NamespaceRole.USER);
        scope = (ThreadBoundScopeSupplier) registry.get(ScopeSupplier.class);
        configs = registry.get(LlmConfigService.class);
        configStore = registry.get(LlmConfigRepository.class);
        prices = registry.get(LlmPriceService.class);
        priceStore = registry.get(LlmPriceRepository.class);
        workflows = registry.get(WorkflowDataRepository.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_namespace_admin_writes_configs_prices_and_workflows() {
        as(CAROL, () -> {
            LlmConfig opus = configs.save(config("opus"));
            configs.save(opus.withApiKey("other"));
            configStore.save(config("haiku"));
            LlmPrice price = prices.save(price("opus"));
            priceStore.save(price("haiku"));
            prices.delete(price.id());
            workflows.save("payroll", new WorkflowData());
            assertThat(workflows.delete("payroll")).isTrue();
            assertThat(configs.delete(opus.id())).isTrue();
        });
        assertThat(configStore.findByName("haiku")).isPresent();
    }

    @Test
    void a_plain_user_writes_none_of_them_and_nothing_is_changed() {
        LlmConfig opus = as(null, () -> configs.save(config("opus")));
        LlmPrice price = as(null, () -> prices.save(price("opus")));
        as(null, () -> workflows.save("payroll", new WorkflowData()));

        as(BOB, () -> {
            assertDenied(() -> configs.save(config("mine")));
            assertDenied(() -> configs.save(opus.withApiKey("stolen")));
            assertDenied(() -> configs.delete(opus.id()));
            assertDenied(() -> configStore.save(config("mine")));
            assertDenied(() -> configStore.deleteById(opus.id()));
            assertDenied(() -> prices.save(LlmPrice.of("opus", "claude-other", LocalDate.now(), BigDecimal.ONE,
                    BigDecimal.TEN)));
            assertDenied(() -> prices.delete(price.id()));
            assertDenied(() -> priceStore.save(price("opus")));
            assertDenied(() -> priceStore.deleteById(price.id()));
            assertDenied(() -> workflows.save("payroll", new WorkflowData()));
            assertDenied(() -> workflows.save("new", new WorkflowData()));
            assertDenied(() -> workflows.delete("payroll"));
            assertDenied(() -> workflows.delete("none"));
        });

        assertThat(configStore.findAll()).extracting(LlmConfig::name).containsExactly("opus");
        assertThat(configStore.findByName("opus").orElseThrow().apiKey()).isEqualTo(opus.apiKey());
        assertThat(prices.getPrices()).hasSize(1);
        assertThat(workflows.listIds()).containsExactly("payroll");
    }

    @Test
    void a_plain_user_still_reads_them_a_config_granted_to_them_included() {
        LlmConfig opus = as(null, () -> configs.save(config("opus")));
        as(null, () -> prices.save(price("opus")));
        as(null, () -> workflows.save("payroll", new WorkflowData()));
        runtime.in(Scope.of(ACME, CAROL)).accessManagement().setGrants(AccessResource.LlmConfig.of("opus"),
                Set.of(AccessGrant.user(runtime.namespaceService().actor(BOB).email())), AccessAction.USE);

        as(BOB, () -> {
            assertThat(registry.get(AccessGuard.class).allows(AccessAction.USE, AccessResource.LlmConfig.of("opus")))
                    .isTrue();
            assertThat(configs.getConfigs()).extracting(LlmConfig::name).containsExactly("opus");
            assertThat(configs.findConfig(opus.id())).isPresent();
            assertThat(configs.findResolvedConfig("opus")).isPresent();
            assertThat(configStore.findByName("opus")).isPresent();
            assertThat(prices.getPrices("opus")).hasSize(1);
            assertThat(workflows.findById("payroll")).isPresent();
            assertDenied(() -> configs.save(opus.withApiKey("stolen")));
        });
    }

    @Test
    void the_system_writes_them_from_a_user_s_request_too_as_seeding_does() {
        as(BOB, () -> scope.callAsSystem(() -> {
            configs.save(config("opus"));
            configStore.save(config("haiku"));
            prices.save(price("opus"));
            workflows.save("payroll", new WorkflowData());
            return null;
        }));

        assertThat(configStore.findAll()).hasSize(2);
        assertThat(workflows.listIds()).containsExactly("payroll");
    }

    @Test
    void the_registry_hands_out_the_checked_stores_and_its_services_are_made_on_them() {
        assertThat(configStore).isInstanceOf(AccessCheckedLlmConfigRepository.class);
        assertThat(priceStore).isInstanceOf(AccessCheckedLlmPriceRepository.class);
        assertThat(workflows).isInstanceOf(AccessCheckedWorkflowRepository.class);
        assertThat(registry.find(AccessGuard.class)).isPresent();
    }

    private static LlmConfig config(String name) {
        return LlmConfig.of(name, StandardLlmModelProvider.ANTHROPIC, "claude-" + name).withApiKey("key");
    }

    private static LlmPrice price(String configName) {
        return LlmPrice.of(configName, "claude-" + configName, LocalDate.now().plusYears(1).withDayOfYear(1),
                BigDecimal.ONE, BigDecimal.TEN);
    }

    private static void assertDenied(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
    }

    /** {@code body} in the namespace, for {@code user}, or for the system where it is null. */
    private <T> T as(UserId user, Supplier<T> body) {
        return scope.runIn(user == null ? Scope.system(ACME) : Scope.of(ACME, user), body);
    }

    private void as(UserId user, Runnable body) {
        scope.runIn(user == null ? Scope.system(ACME) : Scope.of(ACME, user), body);
    }
}
