package ai.mindconnect.agent.starter.session.engine;

import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.agent.session.port.out.SubAgentInheritance;
import ai.mindconnect.agent.session.port.out.UserTimeZone;
import java.net.UnknownHostException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.directory.SessionDirectoryCleanup;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.plugin.jtokkit.JtokkitTokenizerPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.agent.plugin.llm.ModelGatewayPlugin;
import ai.mindconnect.llm.gateway.LlmGatewayPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptRenderer;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.agent.tool.port.out.TimeZones;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.trace.port.out.LlmCallTraceRepository;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperCustomizer;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.namespace.adapter.file.FileNamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.SettingSource;
import ai.mindconnect.taskqueue.LoggingTaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.jdbc.JdbcSharedStateStore;
import ai.mindconnect.taskqueue.jdbc.JdbcTaskStore;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import ai.mindconnect.vectorstore.tools.VectorStores;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.llm.gateway.LlmRepositoryPlugin;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.agent.starter.session.engine.pg.PostgresExports;
import ai.mindconnect.agent.starter.session.engine.pg.PostgresPersistence;
import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;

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
 * application is installed after them, and its {@code Tool}, {@code @ToolMethod}, {@code PermissionRule},
 * {@code SkillDefinition} and {@code AgentDefinition} beans are handed to the builder
 * ({@link ApplicationPartReader}). The settings keep their keys:
 * {@code mindconnect.tools.*}, {@code mindconnect.agent.*},
 * {@code mindconnect.vector-store.*}, {@code mindconnect.task-queue.*}. The LLM configs stated
 * under {@code mindconnect.llm.configs.*} are read beside the stored ones and never stored; see
 * {@link LlmConfigPropertyReader}.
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
                "ai.mindconnect.agent.starter.mcp.McpGatewayAutoConfiguration"})
@Import({SessionAutoConfiguration.Exports.class, SessionAutoConfiguration.ModelAndStoreExports.class,
        PostgresExports.class})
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
        PluginRegistry registry = new DefaultPluginRegistry();
        // A plugin's setting is the application's property of that name under mindconnect — there before
        // any plugin is installed, so one may read its settings while it installs.
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(environment.getProperty("mindconnect." + key)));
        // The LLM configs of the properties, read beside the stored ones; read at once, so a wrong one stops the start.
        List<LlmConfig> configured = LlmConfigPropertyReader.read(environment);
        if (!configured.isEmpty()) {
            registry.provide(ReadOnlyLlmConfigRepository.class, () -> new ReadOnlyLlmConfigRepository(configured));
        }
        String persistence = registry.setting(InstallationSetting.PERSISTENCE);
        // The users' zones where a plugin keeps users, the JVM's for everybody where none does.
        Supplier<TimeZones> zones = () -> registry.find(TimeZones.class).orElseGet(TimeZones::system);

        // Before the runtime's own: the application's services, and the areas beside the agents — the
        // uploads, the models, the workflows. The model plugins take the application's model bundle while
        // they install; a Postgres installation keeps uploads in the database unless another file store
        // is named, and the store plugin's answer is the later one.
        List.of(Plugin.provides("application", into -> {
                    // Asked only by the stores in Postgres.
                    into.provide(DataSource.class, dataSource::getObject);
                    // The application's JSON, as its customizers say; Spring's ObjectMapper is the runtime's.
                    json.orderedStream().forEach(customizer -> into.contribute(JsonMapperCustomizer.class, customizer));
                    // Made from the runtime's services: a store in the database writes its tasks with the runtime's mapper.
                    into.provide(TaskQueue.class, () -> taskQueue(environment, dataSource, into.get(JsonMapperFactory.class)));
                    // Where the queue keeps its tasks it keeps what they share, each session's line of turns:
                    // a restart that kept the turns must not forget their order.
                    if (jdbcTasks(environment)) {
                        into.provide(SharedStateStore.class, () -> new JdbcSharedStateStore(dataSource.getObject(),
                                into.get(JsonMapperFactory.class)).initSchema());
                    }
                    into.provide(UserTimeZone.class, () -> user -> zones.get().zoneOf(user));
                    // A sub-agent works where its caller works; what is kept of the caller's session alone —
                    // its conversation, its title, its attachments — stays the caller's.
                    into.provide(SubAgentInheritance.class, () -> Set.of(Session.WORKING_DIRECTORY,
                            Session.ADDITIONAL_DIRECTORIES)::contains);
                    // The model of what the runtime does on its own account: a title, a summary.
                    Optional.ofNullable(blankToNull(environment.getProperty("mindconnect.agent.stateless.llm-config-name")))
                            .ifPresent(name -> into.provide(BackgroundModel.class,
                                    () -> BackgroundModel.named(name)));
                    // A resolver of the application's own wins; else the sources the plugins contribute.
                    hostBean(context, EnvVarResolver.class)
                            .ifPresent(resolver -> into.provide(EnvVarResolver.class, () -> (EnvVarResolver) resolver));
                    into.provide(LlmModelBundle.class, LlmStandardModelBundle::create);
                    into.provide(HostServiceSource.class, () -> type -> hostBean(context, type));
                }), new NamespaceScopePlugin(), new FileStorePlugin(), new LlmRepositoryPlugin(),
                new WorkflowRepositoryPlugin(), new LlmGatewayPlugin(), new ModelGatewayPlugin())
                .forEach(registry::install);

        var builder = new ManagementRuntimeBuilder()
                .registry(registry)
                .scope(scope)
                .dataDirectory(registry.setting(InstallationSetting.DATA_DIRECTORY))
                // What holds for a tool no rule covers is mindconnect.agent.tools.unruled, read like every
                // setting: unset, a tool that changes things asks and every other runs.
                // The tools bind once the context is up — see toolWarmUp — not while the runtime is built inside it.
                .setting(ToolRegistryPlugin.WARM_UP_AT_START, false)
                // Stored agents write their instructions as Pebble templates.
                .promptRenderer(new PebblePromptRenderer())
                .userHomes()
                // The users and the namespaces are the beans of their starters, installed with the others below.
                .without(UserPlugin.class).without(FileUserPlugin.class)
                .without(NamespacePlugin.class).without(FileNamespacePlugin.class)
                // The task queue is the application's, as mindconnect.task-queue.* says, on files too.
                .without(FileTaskQueuePlugin.class)
                .plugin(new JtokkitTokenizerPlugin());
        // Where the stores keep what they keep; every area keeps it in memory where none says otherwise.
        switch (persistence) {
            case "postgres" -> builder.stores(PostgresPersistence.plugins().toArray(Plugin[]::new));
            case "memory" -> builder.stores();
            default -> FilePersistence.plugins().forEach(builder::plugin);
        }
        // Off unless the installation says so: deleting a chat must not take files with it.
        if (environment.getProperty("mindconnect.sessions.delete-directory", Boolean.class, false)) {
            builder.plugin(Plugin.provides("session-directory-cleanup", into -> into.contribute(
                    SessionCleanup.class,
                    session -> new SessionDirectoryCleanup(into.get(UserHome.class)).deleted(session))));
        }
        more.orderedStream().forEach(builder::plugin);
        // The application's tools, permission rules, skills and agents declared as beans.
        new ApplicationPartReader(context).readInto(builder);
        LlmConfigPropertyReader.defaultConfig(environment, configured).ifPresent(builder::defaultModel);

        // Built in mindconnect.namespace; each namespace's data migrated when it is first used,
        // unless mindconnect.migrations.enabled says otherwise.
        ManagementRuntime runtime = builder.build();
        log.info("Agent runtime built: persistence {}, namespace {}", persistence,
                scope instanceof ThreadBoundScopeSupplier ? "per call"
                        : environment.getProperty("mindconnect.namespace", "local"));
        return new ApplicationRuntime(runtime, registry);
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
            ObjectProvider<LlmConfigRepository> llmConfigs, ObjectProvider<VectorStores> vectorStores,
            ScopeSupplier scope, Environment environment) {
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        // The stores are asked only where there is a key: without one there is nothing to rewrite.
        return event -> encryption.ifAvailable(key -> {
            NamespaceService service = namespaces.getIfAvailable();
            new StoredSecretRewrite(key, llmConfigs.getObject(), vectorStores.getObject(), scope).rewriteIn(service == null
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
        TaskStore store = jdbcTasks(environment)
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

    /** Whether {@code mindconnect.task-queue.store} keeps the tasks in the database. */
    private static boolean jdbcTasks(Environment environment) {
        return "jdbc".equalsIgnoreCase(environment.getProperty("mindconnect.task-queue.store", "memory"));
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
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

    /** Whether {@code name} is one of the runtime's services lifted into the context, by any starter, or this configuration's own. */
    private static boolean exportedHere(ConfigurableListableBeanFactory factory, String name) {
        if (!factory.containsBeanDefinition(name)) {
            return false;
        }
        if (factory.getBeanDefinition(name).getAttribute(RegistryExportRegistrar.EXPORTED) != null) {
            return true;
        }
        return factory.getBeanDefinition(name) instanceof AnnotatedBeanDefinition annotated
                && annotated.getFactoryMethodMetadata() != null
                && SessionAutoConfiguration.class.getName()
                        .equals(annotated.getFactoryMethodMetadata().getDeclaringClassName());
    }

    // ── the runtime itself, for the application's own beans to inject ───────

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

    /**
     * The runtime's services the application's own beans inject, each the registry's, by the names
     * the application always knew them by.
     */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    // Built from the modules the plugins contribute, as the application's customizers say.
                    RegistryExport.of("objectMapper", ObjectMapper.class),
                    RegistryExport.of("jsonMapperFactory", JsonMapperFactory.class),
                    // The users' own values, the namespace's, the process environment.
                    RegistryExport.of("envVarResolver", EnvVarResolver.class).unlessPresent(),
                    RegistryExport.of("runtimeSessionService", SessionService.class),
                    RegistryExport.of("runtimeTurnService", TurnService.class),
                    RegistryExport.of("memoryCompaction", MemoryCompaction.class),
                    RegistryExport.of("agentManagement", AgentManagement.class),
                    RegistryExport.of("sessionManagement", SessionManagement.class),
                    RegistryExport.of("toolActivation", ToolActivation.class),
                    RegistryExport.of("workingDirBrowser", WorkingDirBrowser.class),
                    RegistryExport.of("workingDirPolicy", WorkingDirPolicy.class),
                    RegistryExport.of("userHome", UserHome.class),
                    RegistryExport.of("todoListService", TodoListService.class),
                    RegistryExport.of("userMemoryService", UserMemoryService.class),
                    RegistryExport.of("skillRepository", SkillRepository.class),
                    RegistryExport.of("userSkillDirectory", UserSkillDirectory.class),
                    RegistryExport.of("toolRegistry", ToolRegistry.class),
                    // The operator's tool settings — on files; a Postgres installation has none yet.
                    RegistryExport.of("toolRepository", ToolRepository.class,
                            registry -> registry.find(ToolRepository.class).orElse(null)).unlessPresent());
        }
    }

    /**
     * The models, the traces, the queue, the files and the workflows: the routing chat and the local
     * queue by their classes too (the config test service and the task monitor ask for those), the
     * queue closed with the context.
     */
    static final class ModelAndStoreExports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("llmCallTraceRepository", LlmCallTraceRepository.class),
                    RegistryExport.of("llmConfigRepository", LlmConfigRepository.class),
                    RegistryExport.of("llmPriceRepository", LlmPriceRepository.class),
                    RegistryExport.of("llmEmbedding", LlmEmbeddingGateway.class),
                    RegistryExport.of("llmEmbeddingModel", LlmEmbeddingModel.class),
                    RegistryExport.of("llmTranscription", LlmTranscriptionGateway.class),
                    RegistryExport.of("llmChat", DefaultLlmChatGateway.class),
                    RegistryExport.of("taskQueue", LocalTaskQueue.class,
                            registry -> (LocalTaskQueue) registry.get(TaskQueue.class)).closedBy("close"),
                    RegistryExport.of("fileStore", FileStore.class),
                    RegistryExport.of("vectorStores", VectorStores.class),
                    RegistryExport.of("workflowDataRepository", WorkflowDataRepository.class),
                    RegistryExport.of("workflowInstanceRepository", WorkflowInstanceRepository.class));
        }
    }
}
