package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionService;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedAgentResolver;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Authorization is an optional plugin, so a store or service that keeps definitions or sessions is checked only
 * if the plugin decorates it. A runtime built without Spring is asked for every repository, management and
 * service it provides: each is either protected — decorated by the access plugin — or unchecked by design, and
 * one on neither list fails, so that a new store is not forgotten. With the plugin a plain user's write of each
 * protected kind is refused; without it the services are handed out as they are and nothing is checked.
 */
class AccessPluginCoverageTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");
    private static final String CHECKS = "ai.mindconnect.namespace.access.check";

    /** Decorated by the access plugin, each single write checked against the policy. */
    private static final Set<Class<?>> PROTECTED = Set.of(AgentManagement.class, SessionManagement.class,
            SessionWorkspaceManagement.class, SessionService.class, TurnService.class, UserToolService.class,
            ManagedAgentResolver.class, SkillRepository.class, VectorStoreService.class, LlmConfigRepository.class,
            LlmPriceRepository.class, WorkflowDataRepository.class, ToolSettingsService.class, ConnectionService.class,
            SessionAttachmentService.class, TranscriptionService.class, LlmCallTraceRepository.class);

    /** Not decorated, each for its reason. */
    private static final Map<String, String> UNCHECKED_BY_DESIGN = Map.ofEntries(
            Map.entry("ai.mindconnect.agent.management.agent.AgentEditingService",
                    "made on the decorated AgentManagement"),
            Map.entry("ai.mindconnect.agent.management.skill.SkillEditingService",
                    "made on the decorated SkillRepository; a user's own files are read for that user alone"),
            Map.entry("ai.mindconnect.agent.management.vectorstore.VectorStoreEditingService",
                    "made on the decorated VectorStoreService and FileStore"),
            Map.entry("ai.mindconnect.agent.management.port.out.AgentRepository",
                    "the store below AgentManagement: lists filtered in the query, writes through the management"),
            Map.entry("ai.mindconnect.agent.session.port.out.SessionRepository",
                    "the store below SessionManagement: lists filtered in the query, writes through the management"),
            Map.entry("ai.mindconnect.agent.session.port.out.SessionMessageRepository",
                    "what was said in a session, read and written by its turns and through SessionManagement"),
            Map.entry("ai.mindconnect.agent.tool.port.out.ToolRepository",
                    "the store below ToolSettingsService, read by the turns; using a tool is checked by the tool "
                            + "access hook"),
            Map.entry("ai.mindconnect.agent.tools.todo.TodoListRepository", "a session's own todo list"),
            Map.entry("ai.mindconnect.agent.tools.todo.TodoListService", "a session's own todo list"),
            Map.entry("ai.mindconnect.agent.tools.usermemory.UserMemoryRepository", "kept per user, by the user"),
            Map.entry("ai.mindconnect.agent.tools.usermemory.UserMemoryService", "kept per user, by the user"),
            Map.entry("ai.mindconnect.agent.tools.usermemory.OwnMemoryService", "the scope's user's own memory alone"),
            Map.entry("ai.mindconnect.credentials.port.out.ConnectionRepository",
                    "the store below ConnectionService; OAuth and the tools act for the connection's user"),
            Map.entry("ai.mindconnect.credentials.port.out.OAuthProviderRepository",
                    "the OAuth apps of the installation, which users connect through"),
            Map.entry("ai.mindconnect.llm.management.port.in.LlmConfigService",
                    "made on the decorated LlmConfigRepository and LlmPriceRepository"),
            Map.entry("ai.mindconnect.llm.management.port.in.LlmPriceService",
                    "made on the decorated LlmPriceRepository and LlmConfigRepository"),
            Map.entry("ai.mindconnect.llm.management.port.in.LlmCostService", "reads the costs of sessions"),
            Map.entry("ai.mindconnect.namespace.port.in.NamespaceService",
                    "namespaces and their members, with their own role checks"),
            Map.entry("ai.mindconnect.namespace.port.out.NamespaceRepository", "the store below NamespaceService"),
            Map.entry("ai.mindconnect.plugin.setting.SettingService", "the installation's settings, set at start"),
            Map.entry("ai.mindconnect.user.port.in.ApiTokenService", "a user's own tokens"),
            Map.entry("ai.mindconnect.user.port.out.ApiTokenRepository", "a user's own tokens"),
            Map.entry("ai.mindconnect.user.port.in.NotificationService", "a user's own notifications"),
            Map.entry("ai.mindconnect.user.port.out.NotificationRepository", "a user's own notifications"),
            Map.entry("ai.mindconnect.user.port.in.UserService", "the users, each signed in as themselves"),
            Map.entry("ai.mindconnect.user.port.out.UserRepository", "the store below UserService"),
            Map.entry("ai.mindconnect.user.port.out.UserToolRepository", "a user's own tools"),
            Map.entry("ai.mindconnect.user.port.out.PreferenceRepository", "a user's own preferences"),
            Map.entry("ai.mindconnect.user.service.PreferenceService", "a user's own preferences"),
            Map.entry("ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository",
                    "a workflow's runs, not its definition"));

    private static final VectorStoreTemplate TEMPLATE = VectorStoreTemplate.of("default", "embeddings");

    @TempDir
    Path dir;

    private final DefaultPluginRegistry registry = new DefaultPluginRegistry();
    private ManagementRuntime runtime;

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    private void build(boolean withAccess) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().registry(registry).dataDirectory(dir)
                .modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .plugin(new LlmConfigPlugin(), new WorkflowRepositoryPlugin(), new VectorStorePlugin());
        runtime = (withAccess ? builder : builder.without(AccessPlugin.class)).build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.invite(ACME, CAROL, namespaces.actor(BOB).email(), NamespaceRole.USER);
    }

    @Test
    void every_repository_management_and_service_is_protected_or_unchecked_by_design() throws Exception {
        build(true);

        Set<String> provided = provided(registry);
        Set<String> listed = Stream.concat(PROTECTED.stream().map(Class::getName),
                UNCHECKED_BY_DESIGN.keySet().stream()).collect(Collectors.toSet());

        assertThat(provided.stream().filter(name -> name.matches(".*(Repository|Management|Service)$"))
                .filter(name -> !listed.contains(name)).toList())
                .as("provided, but neither protected nor unchecked by design").isEmpty();
        assertThat(PROTECTED).allSatisfy(type -> {
            assertThat(provided).as("provided").contains(type.getName());
            assertThat(registry.get(type).getClass().getPackageName()).as(type + " decorated").isEqualTo(CHECKS);
        });
        assertThat(UNCHECKED_BY_DESIGN.keySet()).allSatisfy(name ->
                assertThat(registry.get(Class.forName(name)).getClass().getPackageName()).isNotEqualTo(CHECKS));
    }

    @Test
    void a_host_asking_the_runtime_for_the_model_calls_gets_them_checked() {
        build(true);

        assertThat(runtime.get(LlmCallTraceRepository.class).getClass().getPackageName()).isEqualTo(CHECKS);
    }

    @Test
    void with_the_plugin_a_plain_user_writes_no_protected_kind() {
        build(true);
        AgentDefinition helper = AgentDefinition.of("helper", "any").withMaxRounds(5);
        as(null, () -> registry.get(AgentManagement.class).create(ManagedAgent.of(helper)));
        LlmPrice price = as(null, () -> {
            registry.get(LlmConfigRepository.class).save(LlmConfig.of("opus", StandardLlmModelProvider.ANTHROPIC,
                    "claude-opus").withApiKey("key"));
            return price("opus");
        });

        as(BOB, () -> {
            denied(() -> registry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.of("mine", "any"))));
            denied(() -> registry.get(SessionManagement.class).createSession(SessionSpec.of(CAROL, helper)));
            denied(() -> registry.get(SessionService.class).createSession(SessionSpec.of(CAROL, helper)));
            denied(() -> registry.get(UserToolService.class).create(CAROL, NewUserTool.of("group:mcp/orders")));
            denied(() -> registry.get(SkillRepository.class).save(Skill.create("release", "Use when releasing",
                    "Do it.", List.of())));
            denied(() -> registry.get(VectorStoreService.class).saveDefinition(
                    VectorStoreDefinition.fromTemplate("handbook", TEMPLATE, StoreScope.GLOBAL, Optional.empty())));
            denied(() -> registry.get(LlmConfigRepository.class).save(LlmConfig.of("mine",
                    StandardLlmModelProvider.ANTHROPIC, "claude-mine")));
            denied(() -> registry.get(LlmPriceRepository.class).save(price));
            denied(() -> registry.get(WorkflowDataRepository.class).save("payroll", new WorkflowData()));
            denied(() -> registry.get(ToolSettingsService.class).updateToolSettings("bash",
                    ToolSettings.none().withUsersMayAdd(true)));
            denied(() -> registry.get(ConnectionService.class).add(CAROL, "mail", "Carol's", Map.of(), Set.of()));
            return null;
        });
    }

    @Test
    void without_the_plugin_the_services_are_as_the_core_made_them_and_nothing_is_checked() {
        build(false);

        assertThat(registry.find(AccessGuard.class)).isEmpty();
        assertThat(PROTECTED).allSatisfy(type ->
                assertThat(registry.get(type).getClass().getPackageName()).as(type.getName()).isNotEqualTo(CHECKS));
        as(BOB, () -> {
            registry.get(SkillRepository.class).save(Skill.create("release", "Use when releasing", "Do it.", List.of()));
            registry.get(WorkflowDataRepository.class).save("payroll", new WorkflowData());
            registry.get(LlmConfigRepository.class).save(LlmConfig.of("mine", StandardLlmModelProvider.ANTHROPIC,
                    "claude-mine"));
            return registry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.of("mine", "any")));
        });
        assertThat(as(BOB, () -> registry.get(SkillRepository.class).findAll())).extracting(Skill::name)
                .containsExactly("release");
    }

    private <T> T as(UserId user, Callable<T> body) {
        try {
            return registry.get(ScopeSupplier.class).callIn(user == null ? Scope.system(ACME) : Scope.of(ACME, user), body);
        } catch (Exception e) {
            throw e instanceof RuntimeException runtime ? runtime : new IllegalStateException(e);
        }
    }

    private static LlmPrice price(String configName) {
        return LlmPrice.of(configName, "claude-" + configName, LocalDate.now().plusYears(1).withDayOfYear(1),
                BigDecimal.ONE, BigDecimal.TEN);
    }

    private static void denied(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
    }

    /** What the registry provides, by plugin or by default: it does not say, so it is read off its fields. */
    @SuppressWarnings("unchecked")
    private static Set<String> provided(PluginRegistry registry) throws ReflectiveOperationException {
        Set<String> names = new TreeSet<>();
        ((Map<Class<?>, ?>) answer(field(registry, "providers"), "providedBy")).keySet().forEach(type -> names.add(type.getName()));
        ((Map<Class<?>, ?>) field(field(registry, "serviceMaker"), "defaults")).keySet()
                .forEach(type -> names.add(type.getName()));
        return names;
    }

    private static Object answer(Object owner, String method) throws ReflectiveOperationException {
        java.lang.reflect.Method asked = owner.getClass().getDeclaredMethod(method);
        asked.setAccessible(true);
        return asked.invoke(owner);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
