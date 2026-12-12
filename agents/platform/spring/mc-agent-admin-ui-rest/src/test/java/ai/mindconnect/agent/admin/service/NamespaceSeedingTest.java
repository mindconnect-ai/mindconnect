package ai.mindconnect.agent.admin.service;

import ai.mindconnect.extension.service.DefaultExtensionService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.agent.admin.namespaces.GuardedRepositories;
import ai.mindconnect.agent.admin.namespaces.NamespaceWriteGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.service.AccessCheckedSkillRepository;
import ai.mindconnect.agent.management.service.AccessCheckedLlmConfigRepository;
import ai.mindconnect.agent.management.service.AccessCheckedWorkflowRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryExtensionActivationRepository;
import ai.mindconnect.extension.adapter.memory.InMemoryInstalledSeedRepository;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionActivation;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.domain.InstalledSeed;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The per-namespace seeding, end to end through a {@link ThreadBoundScopeSupplier}
 * and an in-memory store per namespace: binding a namespace is what triggers it, as a
 * request does. The seeds are {@code seed-test/} on the test classpath: an
 * LLM config and an agent of the host, and two agents, a skill and a
 * workflow that the manifest of {@code seed-crm} declares.
 */
class NamespaceSeedingTest {

    private static final Namespace LOCAL = new Namespace("local");
    private static final Namespace ERNI = new Namespace("erni");
    private static final ExtensionId CRM = ExtensionId.of("seed-crm");
    private static final List<String> EVERYTHING = List.of(
            "llm-config:seed-test-llm", "agent:host-helper", "agent:crm-assistant", "agent:crm-checker",
            "skill:crm-notes", "workflow:crm-flow");

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule()).registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** What is stored, per namespace — outlives a "restart", which only builds the scope and the seeding anew. */
    private final Map<Namespace, InMemoryLlmConfigRepository> llmStores = new ConcurrentHashMap<>();
    private final Map<Namespace, AgentManagement> agentStores = new ConcurrentHashMap<>();
    private final Map<Namespace, InMemorySkillRepository> skillStores = new ConcurrentHashMap<>();
    private final Map<Namespace, InMemoryWorkflowDataRepository> workflowStores = new ConcurrentHashMap<>();
    private final Map<Namespace, InMemoryInstalledSeedRepository> ledgers = new ConcurrentHashMap<>();
    private final Map<Namespace, InMemoryExtensionActivationRepository> decisions = new ConcurrentHashMap<>();

    private ThreadBoundScopeSupplier scope;
    private SkillRepository skills;
    private LlmConfigRepository llm;
    private WorkflowDataRepository workflows;
    private NamespaceSeeding seeding;
    private final AtomicInteger runs = new AtomicInteger();
    private NamespaceService namespaces;

    @BeforeEach
    void start() {
        namespaces = null;
        restart();
    }

    /**
     * The store of the namespace the scope names, chosen per call — what the file
     * and Postgres adapters do themselves, done here for in-memory stores the
     * test can look into.
     */
    @SuppressWarnings("unchecked")
    private <T> T perNamespace(Class<T> port, Function<Namespace, T> store) {
        return (T) Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[]{port}, (proxy, method, args) -> {
            try {
                return method.invoke(store.apply(scope.namespace()), args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    /** A new process: fresh scope, fresh seeding — the stored data stays. */
    private void restart() {
        scope = ThreadBoundScopeSupplier.strict();
        // Guarded as the admin app guards them: "plain-user" is an admin of nothing but the open default.
        NamespaceService namespaceService = new DefaultNamespaceService(new InMemoryNamespaceRepository(), LOCAL);
        NamespaceWriteGuard guard = NamespaceWriteGuard.deferred(() -> namespaceService, () -> scope, () -> null);
        // LLM configs and workflows checked as the starter checks the application's beans.
        llm = new AccessCheckedLlmConfigRepository(perNamespace(LlmConfigRepository.class,
                ns -> llmStores.computeIfAbsent(ns, n -> new InMemoryLlmConfigRepository(TenantScope.local()))),
                () -> Optional.of(systemManages()));
        AgentManagement agents = new GuardedRepositories.ManagedAgents(perNamespace(
                AgentManagement.class,
                ns -> agentStores.computeIfAbsent(ns, n -> agentStore())), guard);
        // Checked as the registry checks them, by a guard that lets the system alone manage a skill.
        skills = new GuardedRepositories.Skills(new AccessCheckedSkillRepository(perNamespace(SkillRepository.class,
                ns -> skillStores.computeIfAbsent(ns, n -> new InMemorySkillRepository(ScopeSupplier.local()))),
                () -> Optional.of(systemManages())), guard);
        workflows = new AccessCheckedWorkflowRepository(perNamespace(
                WorkflowDataRepository.class,
                ns -> workflowStores.computeIfAbsent(ns, n -> new InMemoryWorkflowDataRepository())),
                () -> Optional.of(systemManages()));
        InstalledSeedRepository installed = perNamespace(InstalledSeedRepository.class,
                ns -> ledgers.computeIfAbsent(ns, n -> new InMemoryInstalledSeedRepository()));
        ExtensionActivationRepository activations = perNamespace(ExtensionActivationRepository.class,
                ns -> decisions.computeIfAbsent(ns, n -> new InMemoryExtensionActivationRepository()));
        ExtensionService extensions = new DefaultExtensionService(new ExtensionRegistry(List.of(crmExtension())), activations);

        NamespaceSeeder seeder = new NamespaceSeeder(new BundledSeeds(mapper, "classpath*:seed-test/", new JsonMapperFactory(List.of(new LlmJsonModule()))),
                llm, agents, skills, workflows, installed, extensions) {
            @Override
            public Report installMissing(Namespace namespace) {
                runs.incrementAndGet();
                return super.installMissing(namespace);
            }
        };
        seeding = new NamespaceSeeding(seeder, provider(ScopeSupplier.class, scope),
                provider(NamespaceService.class, namespaces));
        seeding.afterSingletonsInstantiated();
        runs.set(0);
    }

    /** Everybody reads and uses everything; only the system, a scope without a user, manages. */
    private AccessGuard systemManages() {
        return new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return allows(scope.get().user(), action, what);
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return user == null || action == AccessAction.READ || action == AccessAction.USE;
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                if (!allows(action, what)) {
                    throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
                }
            }
        };
    }

    private static ExtensionManifest.Contributes contributes(ExtensionManifest.Content content) {
        return new ExtensionManifest.Contributes(null, null, content, null, null, null, null, null);
    }

    private static Extension crmExtension() {
        return new Extension(new ExtensionManifest(CRM, "Seed CRM", "1.0", null, null, null, null, true, null,
                contributes(new ExtensionManifest.Content(List.of("crm-assistant", "crm-checker"),
                        List.of("crm-notes"), List.of("crm-flow")))), "test");
    }

    private static <T> ObjectProvider<T> provider(Class<T> type, T bean) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (bean != null) beans.addBean(type.getSimpleName(), bean);
        return beans.getBeanProvider(type);
    }

    /**
     * Work in {@code namespace} as a plain user's request would: binding it is all
     * it takes. The user is an admin of nothing here but the open default
     * namespace, so every seed written elsewhere passes the write guard only
     * because the seeding runs as the installation.
     */
    private <T> T in(Namespace namespace, Supplier<T> body) {
        return scope.runIn(Scope.of(namespace, UserId.of("plain-user")), body);
    }

    private void use(Namespace namespace) {
        in(namespace, () -> null);
    }

    private List<String> agentNames(Namespace namespace) {
        return agentStores.getOrDefault(namespace, agentStore()).getAgents().stream()
                .map(agent -> agent.definition().name()).sorted().toList();
    }

    private static AgentManagement agentStore() {
        return new ai.mindconnect.agent.management.service.RepositoryAgentManagement(new ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository(ai.mindconnect.agent.scope.ScopeSupplier.fixed(new ai.mindconnect.agent.scope.Namespace("test"))));
    }

    private List<String> ledger(Namespace namespace) {
        return ledgers.getOrDefault(namespace, new InMemoryInstalledSeedRepository()).findAll().stream()
                .map(InstalledSeed::key).sorted().toList();
    }

    @Test
    void a_second_namespace_gets_what_the_first_got_on_its_first_use() {
        use(LOCAL);
        use(ERNI);

        for (Namespace namespace : List.of(LOCAL, ERNI)) {
            assertThat(agentNames(namespace)).as(namespace.value())
                    .containsExactly("crm-assistant", "crm-checker", "host-helper");
            assertThat(llmStores.get(namespace).findByName("seed-test-llm")).isPresent();
            assertThat(skillStores.get(namespace).findByName("crm-notes")).isPresent();
            assertThat(workflowStores.get(namespace).exists("crm-flow")).isTrue();
            assertThat(ledger(namespace)).containsExactlyInAnyOrderElementsOf(EVERYTHING);
        }
        assertThat(ledgers.get(ERNI).findAll()).filteredOn(seed -> seed.name().startsWith("crm-"))
                .extracting(InstalledSeed::source).containsOnly("seed-crm");
        assertThat(ledgers.get(ERNI).findAll()).filteredOn(seed -> seed.name().equals("host-helper"))
                .extracting(InstalledSeed::source).containsExactly(InstalledSeed.HOST);
    }

    @Test
    void a_record_that_is_there_is_left_as_it_is_and_counted_as_got() {
        agentStores.computeIfAbsent(ERNI, n -> agentStore()).create(ManagedAgent.of(
                ai.mindconnect.agent.loop.domain.AgentDefinition.of("crm-assistant", "x")
                        .withDescription("Our own, edited")
                        .withInstructions("Be terse.")
                        .withMaxRounds(10)));

        use(ERNI);

        assertThat(agentStores.get(ERNI).findAgentByName("crm-assistant").orElseThrow().definition().description())
                .isEqualTo("Our own, edited");
        assertThat(agentNames(ERNI)).containsExactly("crm-assistant", "crm-checker", "host-helper");
        assertThat(ledger(ERNI)).contains("agent:crm-assistant");
    }

    @Test
    void a_deleted_record_does_not_come_back() {
        use(ERNI);
        in(ERNI, () -> {
            ManagedAgent gone = agentStores.get(ERNI).findAgentByName("crm-assistant").orElseThrow();
            agentStores.get(ERNI).delete(gone.id());
            return null;
        });

        restart();
        use(ERNI);
        in(ERNI, seeding::extensionsChanged);

        assertThat(runs).hasValue(2);
        assertThat(agentNames(ERNI)).containsExactly("crm-checker", "host-helper");
    }

    @Test
    void a_new_seed_reaches_a_namespace_that_was_seeded_before() {
        use(ERNI);
        // An older version shipped everything but crm-checker: the namespace never got it.
        ledgers.put(ERNI, new InMemoryInstalledSeedRepository());
        agentStores.get(ERNI).delete(agentStores.get(ERNI).findAgentByName("crm-checker").orElseThrow().id());
        ledgers.get(ERNI).record(EVERYTHING.stream().filter(key -> !key.equals("agent:crm-checker"))
                .map(key -> InstalledSeed.of(key.substring(0, key.indexOf(':')), key.substring(key.indexOf(':') + 1), null))
                .toList());

        restart();
        use(ERNI);

        assertThat(agentNames(ERNI)).containsExactly("crm-assistant", "crm-checker", "host-helper");
    }

    @Test
    void a_switched_off_extension_installs_nothing_until_it_is_switched_on() {
        decisions.computeIfAbsent(ERNI, n -> new InMemoryExtensionActivationRepository())
                .save(ExtensionActivation.of(CRM, false, UserId.of("admin")));

        use(ERNI);

        assertThat(agentNames(ERNI)).containsExactly("host-helper");
        assertThat(skillStores.getOrDefault(ERNI, new InMemorySkillRepository(ScopeSupplier.local())).findByName("crm-notes")).isEmpty();
        assertThat(workflowStores.getOrDefault(ERNI, new InMemoryWorkflowDataRepository()).exists("crm-flow")).isFalse();
        assertThat(ledger(ERNI)).containsExactlyInAnyOrder("llm-config:seed-test-llm", "agent:host-helper");

        use(LOCAL);
        assertThat(agentNames(LOCAL)).as("switched off in erni only").contains("crm-assistant");

        List<String> installed = in(ERNI, () -> {
            decisions.get(ERNI).save(ExtensionActivation.of(CRM, true, UserId.of("admin")));
            return seeding.extensionsChanged().orElseThrow().installed();
        });

        assertThat(installed).containsExactlyInAnyOrder(
                "agent:crm-assistant", "agent:crm-checker", "skill:crm-notes", "workflow:crm-flow");
        assertThat(agentNames(ERNI)).containsExactly("crm-assistant", "crm-checker", "host-helper");
    }

    @Test
    void it_runs_once_per_namespace() throws Exception {
        use(ERNI);
        use(ERNI);
        in(ERNI, () -> in(LOCAL, () -> in(ERNI, () -> null)));
        Thread other = Thread.ofVirtual().start(() -> use(ERNI));
        other.join();
        seeding.ensure(ERNI);

        assertThat(runs).as("erni once, local once").hasValue(2);
    }

    @Test
    void a_namespace_created_again_under_a_deleted_ones_name_is_seeded_like_a_new_one() {
        use(ERNI);
        assertThat(runs).hasValue(1);

        seeding.deleted(ERNI);
        use(ERNI);

        assertThat(runs).as("seeded again on the first use after the delete").hasValue(2);
    }

    @Test
    void a_namespace_bound_while_it_did_not_exist_is_seeded_once_it_is_created() {
        namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), LOCAL);
        restart();
        // A request that outlived a delete: the namespace is bound, and is not there.
        use(ERNI);
        assertThat(agentStores).doesNotContainKey(ERNI);

        namespaces.create("erni", "ERNI", UserId.of("plain-user"));
        use(ERNI);

        assertThat(agentNames(ERNI)).contains("host-helper");
    }

    /** The seeding runs as the system: what a plain user's request may not manage is installed all the same. */
    @Test
    void the_seeding_writes_a_skill_an_llm_config_and_a_workflow_the_user_whose_request_triggers_it_may_not() {
        use(LOCAL);

        assertThat(skillStores.get(LOCAL).findByName("crm-notes")).isPresent();
        assertThat(llmStores.get(LOCAL).findByName("seed-test-llm")).isPresent();
        assertThat(workflowStores.get(LOCAL).exists("crm-flow")).isTrue();
        assertThatThrownBy(() -> in(LOCAL, () -> skills.save(Skill.create("mine", "Use when mine.", "Do it.",
                List.of())))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> in(LOCAL, () -> {
            llm.save(llmStores.get(LOCAL).findByName("seed-test-llm").orElseThrow().withApiKey("mine"));
            return null;
        })).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> in(LOCAL, () -> workflows.delete("crm-flow"))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void a_namespace_that_does_not_exist_is_not_seeded() {
        namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), LOCAL);
        restart();

        use(new Namespace("deleted-meanwhile"));
        use(LOCAL);

        assertThat(agentStores).doesNotContainKey(new Namespace("deleted-meanwhile"));
        assertThat(agentNames(LOCAL)).contains("host-helper");
    }
}
