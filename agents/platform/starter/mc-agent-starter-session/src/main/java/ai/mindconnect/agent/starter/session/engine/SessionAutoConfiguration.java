package ai.mindconnect.agent.starter.session.engine;

import java.nio.file.Path;
import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.agent.plugin.toolregistry.ToolSettingSource;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.agent.session.api.port.out.SubAgentInheritance;
import ai.mindconnect.agent.session.api.port.out.UserTimeZone;
import ai.mindconnect.agent.plugin.memory.SummaryStore;
import ai.mindconnect.agent.session.api.port.out.ApprovalMemory;
import java.net.UnknownHostException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.management.directory.DirectoryPlugin;
import ai.mindconnect.agent.management.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.management.directory.SessionDirectoryCleanup;
import ai.mindconnect.agent.management.directory.SkillSourcePlugin;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.directory.UserSkillDirectory;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.migration.AppliedMigration;
import ai.mindconnect.agent.migration.MigrationRunner;
import ai.mindconnect.agent.migration.pg.PgMigrationPlugin;
import ai.mindconnect.agent.migration.plugin.FileMigrationPlugin;
import ai.mindconnect.agent.migration.plugin.MigrationPlugin;
import ai.mindconnect.agent.plugin.filestore.FilePlugin;
import ai.mindconnect.agent.plugin.jtokkit.TokenizerPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.api.domain.BackgroundModel;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.SessionSummaryStore;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.permission.SessionApprovalMemory;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.plugin.toolsearch.SessionToolActivation;
import ai.mindconnect.agent.session.api.port.out.ToolActivation;
import ai.mindconnect.agent.plugin.llm.LlmPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptRenderer;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.agent.tool.port.out.TimeZones;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.todo.TodoPlugin;
import ai.mindconnect.agent.tools.usermemory.UserMemoryPlugin;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.trace.plugin.LlmCallTracePlugin;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.filestore.FileStore;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.jackson.JsonMapperCustomizer;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.api.port.out.LlmPriceRepository;
import ai.mindconnect.llm.model.api.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.llm.gateway.api.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.api.port.in.LlmTranscriptionGateway;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.SettingSource;
import ai.mindconnect.taskqueue.LoggingTaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.jdbc.JdbcTaskStore;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import ai.mindconnect.vectorstore.tools.VectorStores;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.plugin.DefaultPluginRegistry;

/**
 * Builds the one {@link ApplicationRuntime} of the application from its
 * settings — the session runtime and the registry it was installed in — and
 * hands out what the application's own beans inject: each export below asks
 * the registry for a service and adds nothing.
 *
 * <p>What the runtime is made of is said once, in {@link #applicationRuntime}:
 * the stores by {@code mindconnect.persistence} ({@code file}, the default,
 * {@code postgres} or {@code memory}), the models, the tools, the files, the
 * directories, the users' channels. Every {@link Plugin} bean of the
 * application is installed after them. The settings keep their keys:
 * {@code mindconnect.tools.*}, {@code mindconnect.agent.*},
 * {@code mindconnect.vector-store.*}, {@code mindconnect.task-queue.*}.
 */
@AutoConfiguration(
        afterName = {
                "ai.mindconnect.agent.starter.namespace.NamespaceAutoConfiguration",
                "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration",
                "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig"},
        beforeName = {
                // Spring Boot makes an ObjectMapper of its own unless there is one: the runtime's is.
                "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration",
                "ai.mindconnect.agent.starter.registry.RegistryAutoConfiguration",
                "ai.mindconnect.agent.starter.workflow.NamespacedWorkflowStoresAutoConfiguration",
                "ai.mindconnect.agent.starter.workflow.McAgentWorkflowStepsAutoConfiguration",
                "ai.mindconnect.mcp.gateway.local.config.McpGatewayAutoConfiguration"})
public class SessionAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SessionAutoConfiguration.class);

    /**
     * The scope the runtime works in, for an application without the
     * namespace starter: one namespace, nobody acting.
     */
    @Bean
    @ConditionalOnMissingBean(ScopeSupplier.class)
    ScopeSupplier scopeSupplier(Environment environment) {
        return ScopeSupplier.fixed(Scope.of(new Namespace(environment.getProperty("mindconnect.namespace", "local"))));
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(ApplicationRuntime.class)
    ApplicationRuntime applicationRuntime(Environment environment, ApplicationContext context, ScopeSupplier scope,
                              ObjectProvider<DataSource> dataSource, ObjectProvider<Plugin> more,
                              ObjectProvider<JsonMapperCustomizer> json) {
        Path dataDirectory = Path.of(environment.getProperty("mindconnect.data.base-dir", "data"));
        String persistence = environment.getProperty("mindconnect.persistence", "file");
        Plugin stores = new PersistencePlugin(persistence, dataDirectory, scope, dataSource::getObject,
                "postgres".equals(environment.getProperty("mindconnect.file-store.backend", "postgres")));
        // What a plugin keeps with the session asks the runtime's session store, once the runtime is built.
        // The application asks the registry for more than sessions: it brings its own.
        PluginRegistry registry = new DefaultPluginRegistry();
        // A plugin's setting is the application's property of that name under mindconnect — there before
        // any plugin is installed, so one may read its settings while it installs.
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(environment.getProperty("mindconnect." + key)));
        // A server switches a tool on; a command line has it unless a rule says otherwise.
        registry.set(PermissionPlugin.UNRULED, PermissionEffect.DENY);
        Supplier<SessionStore> sessions = () -> registry.get(SessionStore.class);
        // The users' zones where a plugin keeps users, the JVM's for everybody where none does.
        Supplier<TimeZones> zones = () -> registry.find(TimeZones.class).orElseGet(TimeZones::system);

        var builder = new SessionRuntimeBuilder()
                .registry(registry)
                // Stored agents write their instructions as Pebble templates.
                .promptRenderer(new PebblePromptRenderer())
                // The application's JSON, as its customizers say; Spring's ObjectMapper is this one.
                .plugin(new JacksonPlugin(json.orderedStream().toList()))
                .plugin(provides("application", into -> {
                    into.provide(ScopeSupplier.class, () -> scope);
                    // Made from the runtime's services: a store in the database writes its tasks with the runtime's mapper.
                    into.provide(TaskQueue.class, () -> taskQueue(environment, dataSource, into.get(JsonMapperFactory.class)));
                    // What a session keeps, it keeps in the session.
                    into.provide(ToolActivation.class, () -> new SessionToolActivation(sessions));
                    into.provide(ApprovalMemory.class, () -> new SessionApprovalMemory(sessions));
                    into.provide(SummaryStore.class, () -> new SessionSummaryStore(sessions));
                    into.provide(UserTimeZone.class, () -> user -> zones.get().zoneOf(user));
                    // A sub-agent works where its caller works; what is kept of the caller's session alone —
                    // its conversation, its title, its attachments — stays the caller's.
                    into.provide(SubAgentInheritance.class, () -> Set.of(ManagedSession.WORKING_DIRECTORY,
                            ManagedSession.ADDITIONAL_DIRECTORIES)::contains);
                    // The model of what the runtime does on its own account: a title, a summary.
                    Optional.ofNullable(blankToNull(environment.getProperty("mindconnect.agent.stateless.llm-config-name")))
                            .ifPresent(name -> into.provide(BackgroundModel.class,
                                    () -> BackgroundModel.named(name)));
                    // A resolver of the application's own wins; else the sources the plugins contribute.
                    hostBean(context, EnvVarResolver.class)
                            .ifPresent(resolver -> into.provide(EnvVarResolver.class, () -> (EnvVarResolver) resolver));
                    into.provide(LlmModelBundle.class, LlmStandardModelBundle::create);
                    into.provide(ToolSettingSource.class, () -> {
                        Map<String, String> tool = toolSettings(environment, dataDirectory, persistence);
                        return key -> Optional.ofNullable(tool.get(key));
                    });
                    into.provide(HostServiceSource.class, () -> type -> hostBean(context, type));
                }))
                // Before the stores: a Postgres installation keeps uploads in the database unless
                // another file store is named, and the store plugin's answer is the later one.
                .plugin(new FilePlugin())
                .plugin(stores)
                // The migrations, with their log where the stores are; run per namespace once the runtime is up.
                .plugin(new MigrationPlugin())
                .plugin(migrationPlace(persistence, dataDirectory))
                .plugin(new LlmPlugin())
                // Every model call of a turn into the trace repository the stores provide.
                .plugin(new LlmCallTracePlugin())
                .plugin(new ToolRegistryPlugin())
                .plugin(new DirectoryPlugin(dataDirectory, blankToNull(environment.getProperty("mindconnect.users.home")),
                        blankToNull(environment.getProperty("mindconnect.tools.working-dir-root")),
                        environment.getProperty("mindconnect.working-dirs.choice", Boolean.class, true),
                        environment.getProperty("mindconnect.agent.instructions.user-dir", "")))
                .plugin(new SkillSourcePlugin(
                        UserSkillDirectory.of(environment.getProperty("mindconnect.agent.skills.user-dir", ""))))
                .plugin(new ProjectAgentPlugin())
                .plugin(new ManagementPlugin())
                .plugin(new AttachmentPlugin())
                .plugin(new ToolResultPlugin())
                .plugin(new TodoPlugin())
                .plugin(new UserMemoryPlugin())
                .plugin(new TokenizerPlugin());
        // Off unless the installation says so: deleting a chat must not take files with it.
        if (environment.getProperty("mindconnect.sessions.delete-directory", Boolean.class, false)) {
            builder.plugin(provides("session-directory-cleanup", into -> into.contribute(
                    SessionCleanup.class,
                    session -> new SessionDirectoryCleanup(into.get(UserHome.class)).deleted(session))));
        }
        more.orderedStream().forEach(builder::plugin);

        // Start-up work — schema, the first look at the stores — runs in the default namespace;
        // a strict scope would otherwise refuse the unbound main thread.
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        SessionRuntime runtime = StartupScope.call(scope, startup, builder::build);
        if (environment.getProperty("mindconnect.migrations.enabled", Boolean.class, true)) {
            migrateNamespaces(registry, scope, startup);
        }
        log.info("Agent runtime built: persistence {}, namespace {}", persistence,
                scope instanceof ThreadBoundScopeSupplier ? "per call" : startup.value());
        return new ApplicationRuntime(runtime, registry);
    }

    /**
     * Brings every namespace's data up to this version, with the migrations it
     * has not had, the first time the namespace is used after start — a
     * namespace bound for the first time waits for it — or at once where there
     * is one namespace only.
     */
    private static void migrateNamespaces(PluginRegistry registry, ScopeSupplier scope, Namespace startup) {
        Consumer<Namespace> prepare = namespace -> {
            MigrationRunner migrations = registry.get(MigrationRunner.class);
            for (AppliedMigration applied : migrations.run()) {
                log.info("Migration {} ({}) in namespace {}: {}", applied.id(), applied.version(),
                        namespace.value(), applied.report());
            }
            log.info("Data of namespace {} at version {}", namespace.value(),
                    migrations.dataVersion().orElse("(none migrated)"));
        };
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            bound.onBind(new NamespaceFirstUse("Migrating data", prepare));
        } else {
            StartupScope.run(scope, startup, () -> prepare.accept(startup));
        }
    }

    /** Where the migrations keep their log and find the earlier runtime's data: where the stores are. */
    private static Plugin migrationPlace(String persistence, Path dataDirectory) {
        return switch (persistence) {
            case "postgres" -> new PgMigrationPlugin();
            // Nothing is kept: the log lasts as long as the process, and there is no earlier data.
            case "memory" -> provides("migrations-memory", registry -> { });
            default -> new FileMigrationPlugin(dataDirectory);
        };
    }

    /** The tools bind their providers once the context is up — not while it is still refreshing. */
    @Bean
    ApplicationListener<ContextRefreshedEvent> toolWarmUp(PluginRegistry registry, ScopeSupplier scope, Environment environment) {
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        return event -> StartupScope.run(scope, startup, () -> registry.get(ToolRegistryPlugin.class).warmUp());
    }

    /**
     * Stores what an earlier encryption scheme wrote in the current one, in every namespace, once the
     * context is up. Without an encryption key nothing is stored encrypted, and nothing is rewritten.
     */
    @Bean
    ApplicationListener<ContextRefreshedEvent> storedSecretRewrite(
            ObjectProvider<EncryptionHelper> encryption, ObjectProvider<NamespaceService> namespaces,
            LlmConfigRepository llmConfigs, VectorStores vectorStores, ScopeSupplier scope, Environment environment) {
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        return event -> encryption.ifAvailable(key -> {
            NamespaceService service = namespaces.getIfAvailable();
            new StoredSecretRewrite(key, llmConfigs, vectorStores, scope).rewriteIn(service == null
                    ? List.of(startup)
                    : service.all().stream().map(NamespaceDefinition::id).toList());
        });
    }

    /**
     * The queue: in memory, finished tasks kept for the task monitor (retention
     * unset = keep) — unless {@code mindconnect.task-queue.*} says otherwise.
     */
    private static LocalTaskQueue taskQueue(Environment environment, ObjectProvider<DataSource> dataSource,
                                            JsonMapperFactory json) {
        TaskStore store = "jdbc".equalsIgnoreCase(environment.getProperty("mindconnect.task-queue.store", "memory"))
                ? new JdbcTaskStore(dataSource.getObject(),
                        Optional.ofNullable(blankToNull(environment.getProperty("mindconnect.task-queue.node-id")))
                                .orElseGet(SessionAutoConfiguration::defaultNodeId),
                        environment.getProperty("mindconnect.task-queue.lease", Duration.class, Duration.ofSeconds(30)), json)
                        .initSchema()
                : new InMemoryTaskStore();
        LocalTaskQueue queue = new LocalTaskQueue(store);
        queue.addListener(LoggingTaskListener.failuresOnly());
        queue.withRetention(environment.getProperty("mindconnect.task-queue.retention", Duration.class));
        Optional.ofNullable(environment.getProperty("mindconnect.task-queue.maintenance-interval", Duration.class))
                .ifPresent(queue::withMaintenanceInterval);
        return queue;
    }

    private static String defaultNodeId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            host = "node";
        }
        return host + "-" + ProcessHandle.current().pid();
    }

    /** What a tool reads by key, from the same properties the application always read. */
    private static Map<String, String> toolSettings(Environment environment, Path dataDirectory, String persistence) {
        Map<String, String> settings = new HashMap<>();
        settings.put("dataBaseDir", dataDirectory.toString());
        settings.put("defaultBaseDir", environment.getProperty("mindconnect.tools.base-dir", System.getProperty("user.home")));
        settings.put("tavilyApiKey", environment.getProperty("mindconnect.tools.tavily-api-key", ""));
        settings.put("codeExecRuntime", environment.getProperty("mindconnect.code-exec.runtime", "auto"));
        settings.put("codeExecNetwork", environment.getProperty("mindconnect.code-exec.network", "none"));
        settings.put("codeExecLanguages", environment.getProperty("mindconnect.code-exec.languages", ""));
        settings.put("codeExecMemory", environment.getProperty("mindconnect.code-exec.memory", "512m"));
        settings.put("codeExecCpus", environment.getProperty("mindconnect.code-exec.cpus", "1"));
        settings.put("codeExecTimeoutSeconds", environment.getProperty("mindconnect.code-exec.timeout-seconds", "60"));
        settings.put("codeExecIdleSeconds", environment.getProperty("mindconnect.code-exec.idle-seconds", "600"));
        // Unset: memory — or, under Postgres persistence, pgvector when the database has it.
        settings.put("vectorStoreBackend", environment.getProperty("mindconnect.vector-store.backend", ""));
        settings.put("vectorStoreUrl", environment.getProperty("mindconnect.vector-store.url", ""));
        settings.put("vectorStoreUser", environment.getProperty("mindconnect.vector-store.user", ""));
        settings.put("vectorStorePassword", environment.getProperty("mindconnect.vector-store.password", ""));
        settings.put("vectorStoreEmbeddingConfig",
                environment.getProperty("mindconnect.vector-store.embedding-config", "embeddings"));
        settings.put("fileStoreBackend", environment.getProperty("mindconnect.file-store.backend",
                "postgres".equals(persistence) ? "postgres" : "filesystem"));
        return settings;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static Plugin provides(String name, Consumer<PluginRegistry> install) {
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
     * A bean of the host for a type the runtime has no service of — never one
     * of the exports below. Those hand the runtime's own services to the
     * application, so resolving one while the runtime is still being built
     * asks Spring for the runtime again: a cycle that stops the application
     * from starting.
     */
    static Optional<?> hostBean(ApplicationContext context, Class<?> type) {
        if (!(context.getAutowireCapableBeanFactory() instanceof ConfigurableListableBeanFactory factory)) {
            return Optional.ofNullable(context.getBeanProvider(type).getIfUnique());
        }
        List<String> hosts = Arrays.stream(factory.getBeanNamesForType(type, true, false))
                .filter(name -> !exportedHere(factory, name))
                .toList();
        if (hosts.size() > 1) {
            // Several: the primary one, as getIfUnique would pick.
            hosts = hosts.stream()
                    .filter(name -> factory.containsBeanDefinition(name) && factory.getBeanDefinition(name).isPrimary())
                    .toList();
        }
        return hosts.size() == 1 ? Optional.of(factory.getBean(hosts.get(0), type)) : Optional.empty();
    }

    /** Whether {@code name} is one of this configuration's exports of the runtime's services. */
    private static boolean exportedHere(ConfigurableListableBeanFactory factory, String name) {
        if (!factory.containsBeanDefinition(name)) {
            return false;
        }
        return factory.getBeanDefinition(name) instanceof AnnotatedBeanDefinition annotated
                && annotated.getFactoryMethodMetadata() != null
                && SessionAutoConfiguration.class.getName()
                        .equals(annotated.getFactoryMethodMetadata().getDeclaringClassName());
    }

    // ── the runtime's services, for the application's own beans to inject ───

    /** The session runtime; the application runtime closes it. */
    @Bean(destroyMethod = "")
    SessionRuntime sessionRuntime(ApplicationRuntime runtime) {
        return runtime.sessionRuntime();
    }

    /** The registry the runtime's plugins were installed in, started; the application runtime closes it. */
    @Bean(destroyMethod = "")
    PluginRegistry pluginRegistry(ApplicationRuntime runtime) {
        return runtime.registry();
    }

    /** The runtime's mapper: built from the modules its plugins contribute, as the application's customizers say. */
    @Bean ObjectMapper objectMapper(PluginRegistry r) { return r.get(ObjectMapper.class); }
    @Bean JsonMapperFactory jsonMapperFactory(PluginRegistry r) { return r.get(JsonMapperFactory.class); }
    /** Where a {@code ${VAR}} resolves: the users' own values, the namespace's, the process environment. */
    @Bean @ConditionalOnMissingBean(EnvVarResolver.class)
    EnvVarResolver envVarResolver(PluginRegistry r) { return r.get(EnvVarResolver.class); }
    /** The database every Postgres store works on, around the runtime's mapper. */
    @Bean @ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "postgres")
    Sql mindconnectSql(PluginRegistry r) { return r.get(Sql.class); }
    @Bean SessionService runtimeSessionService(SessionRuntime r) { return r.sessionService(); }
    @Bean TurnService runtimeTurnService(SessionRuntime r) { return r.turnService(); }
    @Bean MemoryCompaction memoryCompaction(PluginRegistry r) { return r.get(MemoryCompaction.class); }
    @Bean AgentManagement agentManagement(PluginRegistry r) { return r.get(AgentManagement.class); }
    @Bean SessionManagement sessionManagement(PluginRegistry r) { return r.get(SessionManagement.class); }
    @Bean ToolActivation toolActivation(PluginRegistry r) { return r.get(ToolActivation.class); }
    @Bean WorkingDirBrowser workingDirBrowser(PluginRegistry r) { return r.get(WorkingDirBrowser.class); }
    @Bean WorkingDirPolicy workingDirPolicy(PluginRegistry r) { return r.get(WorkingDirPolicy.class); }
    @Bean UserHome userHome(PluginRegistry r) { return r.get(UserHome.class); }
    @Bean TodoListService todoListService(PluginRegistry r) { return r.get(TodoListService.class); }
    @Bean UserMemoryService userMemoryService(PluginRegistry r) { return r.get(UserMemoryService.class); }
    @Bean SkillRepository skillRepository(PluginRegistry r) { return r.get(SkillRepository.class); }
    @Bean UserSkillDirectory userSkillDirectory(PluginRegistry r) { return r.get(UserSkillDirectory.class); }
    @Bean LlmCallTraceRepository llmCallTraceRepository(PluginRegistry r) { return r.get(LlmCallTraceRepository.class); }
    @Bean ToolRegistry toolRegistry(PluginRegistry r) { return r.get(ToolRegistry.class); }
    @Bean LlmConfigRepository llmConfigRepository(PluginRegistry r) { return r.get(LlmConfigRepository.class); }
    @Bean LlmPriceRepository llmPriceRepository(PluginRegistry r) { return r.get(LlmPriceRepository.class); }
    @Bean LlmEmbeddingGateway llmEmbedding(PluginRegistry r) { return r.get(LlmEmbeddingGateway.class); }
    @Bean LlmEmbeddingModel llmEmbeddingModel(PluginRegistry r) { return r.get(LlmEmbeddingModel.class); }
    @Bean LlmTranscriptionGateway llmTranscription(PluginRegistry r) { return r.get(LlmTranscriptionGateway.class); }
    /** The routing chat by its class too: the config test service asks for the concrete type. */
    @Bean DefaultLlmChatGateway llmChat(PluginRegistry r) { return r.get(DefaultLlmChatGateway.class); }
    /** The queue by its class too: the task monitor reads the local queue's records. Closed with the context. */
    @Bean(destroyMethod = "close") LocalTaskQueue taskQueue(PluginRegistry r) { return (LocalTaskQueue) r.get(TaskQueue.class); }
    @Bean FileStore fileStore(PluginRegistry r) { return r.get(FileStore.class); }
    @Bean VectorStores vectorStores(PluginRegistry r) { return r.get(VectorStores.class); }
    @Bean WorkflowDataRepository workflowDataRepository(PluginRegistry r) { return r.get(WorkflowDataRepository.class); }
    @Bean WorkflowInstanceRepository workflowInstanceRepository(PluginRegistry r) { return r.get(WorkflowInstanceRepository.class); }

    /** The operator's tool settings — on files; a Postgres installation has none yet. */
    @Bean
    @ConditionalOnMissingBean(ToolRepository.class)
    ToolRepository toolRepository(PluginRegistry r) {
        return r.find(ToolRepository.class).orElse(null);
    }
}
