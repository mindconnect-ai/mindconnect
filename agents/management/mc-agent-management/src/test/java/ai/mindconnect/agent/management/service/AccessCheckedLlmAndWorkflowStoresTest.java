package ai.mindconnect.agent.management.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.llm.management.service.DefaultLlmPriceService;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * LLM configs, their prices and workflows as the checked wrappers hand them out: writing one is managing it —
 * the manager and the system may, a plain user may not and nothing changes — reading is everybody's, and where
 * no guard is installed nothing is checked. The installation's real policy is proven in the starter's
 * {@code LlmAndWorkflowWriteAccessTest}.
 */
class AccessCheckedLlmAndWorkflowStoresTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId MANAGER = UserId.of("max");
    private static final UserId BEN = UserId.of("ben");

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(caller.get(), action, what);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return user == null || user.equals(MANAGER) || action == AccessAction.READ || action == AccessAction.USE;
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.of(TEST, caller.get())), action, what);
            }
        }
    };

    private final LlmConfigRepository storedConfigs = new InMemoryLlmConfigRepository(TenantScope.local());
    private final LlmPriceRepository storedPrices = new InMemoryLlmPriceRepository(TenantScope.local());
    private final WorkflowDataRepository storedWorkflows = new InMemoryWorkflowDataRepository();

    @Test
    void the_manager_and_the_system_write_them() {
        Stores stores = new Stores(() -> Optional.of(guard));
        for (UserId who : new UserId[]{MANAGER, null}) {
            caller.set(who);
            LlmConfig opus = stores.configs.save(config("opus"));
            stores.configStore.save(opus.withApiKey("other"));
            LlmPrice price = stores.prices.save(price("opus"));
            stores.priceStore.save(price);
            stores.prices.delete(price.id());
            stores.workflows.save("payroll", new WorkflowData());
            assertThat(stores.workflows.delete("payroll")).isTrue();
            assertThat(stores.configs.delete(opus.id())).isTrue();
        }
    }

    @Test
    void a_plain_user_writes_none_of_them_but_reads_them_all() {
        Stores stores = new Stores(() -> Optional.of(guard));
        LlmConfig opus = stores.configs.save(config("opus"));
        LlmPrice price = stores.prices.save(price("opus"));
        stores.workflows.save("payroll", new WorkflowData());
        caller.set(BEN);

        denied(() -> stores.configs.save(config("mine")));
        denied(() -> stores.configs.save(opus.withApiKey("stolen")));
        denied(() -> stores.configs.delete(opus.id()));
        denied(() -> stores.configStore.save(opus.withApiKey("stolen")));
        denied(() -> stores.configStore.deleteById(opus.id()));
        // A price of another model, which the service would take: only the check is in the way.
        denied(() -> stores.prices.save(LlmPrice.of("opus", "claude-other", LocalDate.now(), BigDecimal.ONE,
                BigDecimal.TEN)));
        denied(() -> stores.prices.delete(price.id()));
        denied(() -> stores.priceStore.save(price("opus")));
        denied(() -> stores.priceStore.deleteById(price.id()));
        denied(() -> stores.workflows.save("payroll", new WorkflowData()));
        denied(() -> stores.workflows.delete("payroll"));

        assertThat(stores.configs.getConfigs()).extracting(LlmConfig::name).containsExactly("opus");
        assertThat(stores.configStore.findByName("opus").orElseThrow().apiKey()).isEqualTo(opus.apiKey());
        assertThat(stores.prices.getPrices()).hasSize(1);
        assertThat(stores.priceStore.findAll()).hasSize(1);
        assertThat(stores.workflows.findById("payroll")).isPresent();
    }

    @Test
    void without_a_guard_everybody_writes_them() {
        Stores stores = new Stores(Optional::empty);
        caller.set(BEN);

        LlmConfig opus = stores.configs.save(config("opus"));
        stores.prices.save(price("opus"));
        stores.workflows.save("payroll", new WorkflowData());
        assertThat(stores.configs.delete(opus.id())).isTrue();
    }

    private final class Stores {
        final LlmConfigService configs;
        final LlmConfigRepository configStore;
        final LlmPriceService prices;
        final LlmPriceRepository priceStore;
        final WorkflowDataRepository workflows;

        Stores(Supplier<Optional<AccessGuard>> guard) {
            configStore = new AccessCheckedLlmConfigRepository(storedConfigs, guard);
            priceStore = new AccessCheckedLlmPriceRepository(storedPrices, guard);
            // The registry's services are made on its stores, which are the checked ones.
            configs = new DefaultLlmConfigService(configStore, priceStore);
            prices = new DefaultLlmPriceService(priceStore, configStore);
            workflows = new AccessCheckedWorkflowRepository(storedWorkflows, guard);
        }
    }

    private static LlmConfig config(String name) {
        return LlmConfig.of(name, StandardLlmModelProvider.ANTHROPIC, "claude-" + name).withApiKey("key");
    }

    private static LlmPrice price(String configName) {
        return LlmPrice.of(configName, "claude-" + configName, LocalDate.now().plusYears(1).withDayOfYear(1),
                BigDecimal.ONE, BigDecimal.TEN);
    }

    private static void denied(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
    }
}
