package ai.mindconnect.agent.starter.session;

import ai.mindconnect.agent.plugin.toolregistry.HostServiceSource;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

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
import org.springframework.util.ClassUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.directory.SessionDirectoryCleanup;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.plugin.llm.ModelGatewayPlugin;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionPlugin;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.gateway.plugin.LlmGatewayPlugin;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.llm.management.port.in.LlmCostService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle;
import ai.mindconnect.llm.model.assemblyai.AssemblyAiModelBundle;
import ai.mindconnect.namespace.adapter.file.FileNamespacePlugin;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * Builds the one {@link ApplicationRuntime} of the application from its
 * settings — the session runtime and the registry it was installed in — and
 * hands out what the application's own beans inject: each export below asks
 * the registry for a service and adds nothing, but that the LLM configs and the
 * workflows take their access grants along when they are renamed or deleted.
 *
 * <p>What the runtime is made of is said once, in {@link #applicationRuntime};
 * the stores follow {@code mindconnect.persistence.kind} ({@code file}, the default,
 * {@code postgres} or {@code memory}; formerly {@code mindconnect.persistence}), each store found on the
 * class path choosing itself, so one may differ ({@code mindconnect.persistence.llm-traces.kind}); every
 * {@link Plugin} bean of the application is installed after the built-in ones. A provider of the application's own is an
 * {@link LlmModelProvider} bean, which a config of the properties may name, and an
 * {@link LlmModelBundle} bean that serves its chat model.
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
                "ai.mindconnect.agent.starter.workflow.AgentWorkflowStepsAutoConfiguration",
                "ai.mindconnect.agent.starter.mcp.McpGatewayAutoConfiguration"})
@Import({SessionAutoConfiguration.Exports.class, SessionAutoConfiguration.ModelAndStoreExports.class})
public class SessionAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SessionAutoConfiguration.class);
    /** Named, not referenced: an application on files carries neither the Postgres adapters nor the driver. */
    private static final String POSTGRES_STARTER = "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig";

    /**
     * The runtime's scope supplier, for an application without the namespace starter: one namespace,
     * whose system acts where nothing is bound. The runtime is built with it, so it is the runtime's one.
     */
    @Bean
    @ConditionalOnMissingBean(ScopeSupplier.class)
    ThreadBoundScopeSupplier scopeSupplier(Environment environment) {
        return ScopeSupplier.withHome(new Namespace(environment.getProperty("mindconnect.namespace", "local")));
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(ApplicationRuntime.class)
    ApplicationRuntime applicationRuntime(Environment environment, ApplicationContext context, ThreadBoundScopeSupplier scope,
                              ObjectProvider<DataSource> dataSource, ObjectProvider<Plugin> more,
                              ObjectProvider<JsonMapperCustomizer> json) {
        PluginRegistry registry = new DefaultPluginRegistry();
        // A plugin's setting is the application's property of that name under mindconnect — there before
        // any plugin is installed, so one may read its settings while it installs.
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(environment.getProperty("mindconnect." + key)));
        // The LLM configs of the properties, read beside the stored ones; read at once, so a wrong one stops the start.
        List<LlmConfig> configured = LlmConfigPropertyReader.read(environment,
                context.getBeanProvider(LlmModelProvider.class).orderedStream().toArray(LlmModelProvider[]::new));
        if (!configured.isEmpty()) {
            registry.provide(ReadOnlyLlmConfigRepository.class, () -> new ReadOnlyLlmConfigRepository(configured));
        }
        // Each store found on the class path chooses itself by its PersistenceSetting: persistence.kind, formerly persistence.
        Persistence persistence = registry.get(SettingService.class).get(PersistenceSetting.class).kind();
        String taskQueue = registry.setting(InstallationSetting.TASK_QUEUE_PERSISTENCE);

        // Before the runtime's own: the application's services, and the areas beside the agents.
        List.of(Plugin.of("application", into -> {
                    into.provide(DataSource.class, dataSource::getObject);
                    // Spring's ObjectMapper is the runtime's, so the application's customizers go into it.
                    json.orderedStream().forEach(customizer -> into.contribute(JsonMapperCustomizer.class, customizer));
                    if (InstallationSetting.MEMORY.equals(taskQueue)) {
                        into.provide(TaskQueue.class, () -> taskQueue(into));
                    }
                    Optional.ofNullable(blankToNull(environment.getProperty("mindconnect.agent.stateless.llm-config-name")))
                            .ifPresent(name -> into.provide(BackgroundModel.class,
                                    () -> BackgroundModel.named(name)));
                    // A resolver of the application's own wins; else the sources the plugins contribute.
                    hostBean(context, EnvVarResolver.class)
                            .ifPresent(resolver -> into.provide(EnvVarResolver.class, () -> (EnvVarResolver) resolver));
                    // Ours, and the chat models of a provider of the application's own beside them.
                    into.provide(LlmModelBundle.class, () -> new ApplicationModelBundle(
                            List.of(StandardLlmModelBundle.create(), AssemblyAiModelBundle.create()),
                            context.getBeanProvider(LlmModelBundle.class).orderedStream().toList()));
                    into.provide(HostServiceSource.class, () -> type -> hostBean(context, type));
                }), new NamespaceScopePlugin(), new FileStorePlugin(), new SessionAttachmentPlugin(), new LlmConfigPlugin(),
                new WorkflowRepositoryPlugin(), new LlmGatewayPlugin(), new ModelGatewayPlugin(),
                new TranscriptionPlugin())
                .forEach(registry::install);

        var builder = new ManagementRuntimeBuilder()
                .registry(registry)
                .scope(scope)
                .dataDirectory(registry.setting(InstallationSetting.DATA_DIRECTORY))
                // What holds for a tool no rule decides is mindconnect.agent.tools.permission-mode, read like
                // every setting: DEFAULT, a tool that changes things asks and every other runs.
                // The tools bind once the context is up — see toolWarmUp — not while the runtime is built inside it.
                .setting(ToolRegistryPlugin.WARM_UP_AT_START, false)
                // Nor do turns an earlier process left run before: see runtimeWork.
                .workLater()
                .userHomes()
                // The users and the namespaces are the beans of their starters, installed with the others below.
                .without(UserPlugin.class).without(FileUserPlugin.class)
                .without(NamespacePlugin.class).without(FileNamespacePlugin.class)
                // The task queue is the application's, as mindconnect.task-queue.* says, whatever the persistence.
                .without(FileTaskQueuePlugin.class);
        // While sign-in is off every request is the one dev user: the users of the open default namespace
        // oversee each other's sessions, and the dev user is the installation's admin — unless
        // mindconnect.access.open-default-namespace-overseers and mindconnect.access.installation-admins say otherwise.
        boolean signInOff = !environment.getProperty("mindconnect.auth.enabled", Boolean.class, false);
        if (environment.getProperty("mindconnect." + AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS.key()) == null) {
            builder.setting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS, signInOff);
        }
        if (signInOff && environment.getProperty("mindconnect." + AccessPlugin.INSTALLATION_ADMINS.key()) == null) {
            builder.setting(AccessPlugin.INSTALLATION_ADMINS,
                    environment.getProperty("mindconnect.auth.dev-user", "mc_user"));
        }
        OptionalAdapters.addTo(builder);
        if (persistence == Persistence.POSTGRES
                && !ClassUtils.isPresent(POSTGRES_STARTER, context.getClassLoader())) {
            throw new IllegalStateException("mindconnect.persistence.kind=postgres needs mc-agent-starter-postgres "
                    + "on the class path: it brings the Postgres stores, the task queue there and the driver");
        }
        // On files, so the mc command can work on the same data directory and a waiting turn outlives the process.
        if (InstallationSetting.FILE.equals(taskQueue)) {
            builder.plugin(new FileTaskQueuePlugin());
        }
        if (InstallationSetting.POSTGRES.equals(taskQueue)) {
            // The queue itself is a Plugin bean of mc-agent-starter-postgres, installed with the others below.
            if (persistence != Persistence.POSTGRES) {
                throw new IllegalStateException("mindconnect.task-queue.persistence=postgres needs "
                        + "mindconnect.persistence.kind=postgres");
            }
        }
        // Off unless the installation says so: deleting a chat must not take files with it.
        if (environment.getProperty("mindconnect.sessions.delete-directory", Boolean.class, false)) {
            builder.plugin(Plugin.of("session-directory-cleanup", into -> into.contribute(
                    SessionCleanup.class,
                    session -> new SessionDirectoryCleanup(into.get(UserHome.class)).deleted(session))));
        }
        more.orderedStream().forEach(builder::plugin);
        new ApplicationPartReader(context).readInto(builder);
        LlmConfigPropertyReader.defaultConfig(environment, configured).ifPresent(builder::defaultModel);

        // Built in mindconnect.namespace; each namespace's data migrated when it is first used,
        // unless mindconnect.migrations.enabled says otherwise.
        LocalManagementRuntime runtime = builder.build();
        log.info("Agent runtime built: persistence {}, namespace {}", persistence.name().toLowerCase(Locale.ROOT),
                scope.home().isEmpty() ? "per call"
                        : environment.getProperty("mindconnect.namespace", "local"));
        return new ApplicationRuntime(runtime, registry);
    }

    /** The tools bind their providers once the context is up — not while it is still refreshing. */
    @Bean
    ApplicationListener<ContextRefreshedEvent> toolWarmUp(PluginRegistry registry, ScopeSupplier scope, Environment environment) {
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        return event -> StartupScope.run(scope, startup, () -> registry.get(ToolRegistryPlugin.class).warmUp());
    }

    /** Turns run once the context is up: their tools are made with the application's own beans. */
    @Bean
    ApplicationListener<ContextRefreshedEvent> runtimeWork(PluginRegistry registry, ScopeSupplier scope, Environment environment) {
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        return event -> StartupScope.run(scope, startup, registry::startWork);
    }

    /**
     * Stores what an earlier encryption scheme wrote in the current one, in every namespace, once the
     * context is up. Without an encryption key nothing is stored encrypted, and nothing is rewritten.
     */
    @Bean
    ApplicationListener<ContextRefreshedEvent> storedSecretRewrite(
            ObjectProvider<SecretCipher> encryption, ObjectProvider<NamespaceService> namespaces,
            ObjectProvider<LlmConfigRepository> llmConfigs, ObjectProvider<VectorStoreService> vectorStores,
            ScopeSupplier scope, Environment environment) {
        Namespace startup = new Namespace(environment.getProperty("mindconnect.namespace", "local"));
        // The stores are asked only where there is a key: without one there is nothing to rewrite.
        return event -> encryption.ifAvailable(key -> {
            NamespaceService service = namespaces.getIfAvailable();
            new StoredSecretRewrite(key, llmConfigs.getObject(), vectorStores.getObject(), scope).rewriteIn(service == null
                    ? List.of(startup)
                    : service.getNamespaces().stream().map(NamespaceDefinition::id).toList());
        });
    }

    /** The queue in memory; finished tasks are kept for the task monitor as long as {@code mindconnect.task-queue.retention} says. */
    private static LocalTaskQueue taskQueue(PluginRegistry registry) {
        return TaskQueuePlugin.localQueue(new InMemoryTaskStore(), registry);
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

    /**
     * The management runtime; the application runtime closes it. Its services act for the scope of the
     * calling thread: in a web request the one the server's filter bound, else the runtime's own.
     */
    @Bean(destroyMethod = "")
    LocalManagementRuntime managementRuntime(ApplicationRuntime runtime) {
        return runtime.managementRuntime();
    }

    /** The registry the runtime's plugins were installed in, started; the application runtime closes it. */
    @Bean(destroyMethod = "")
    PluginRegistry pluginRegistry(ApplicationRuntime runtime) {
        return runtime.registry();
    }

    /** The runtime's services the application's own beans inject, each the registry's. */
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
                    // The operator's tool settings, on files only; a Postgres installation has none.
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
                    // Reads answer only what the caller may read; writes are checked where the access plugin
                    // decorates the registry's store, the service made on it.
                    RegistryExport.of("llmConfigService", LlmConfigService.class, ReadCheckedLlmConfigService::of),
                    RegistryExport.of("llmPriceService", LlmPriceService.class),
                    RegistryExport.of("llmCostService", LlmCostService.class),
                    RegistryExport.of("llmEmbedding", LlmEmbeddingGateway.class),
                    RegistryExport.of("llmEmbeddingModel", LlmEmbeddingModel.class),
                    RegistryExport.of("llmTranscription", LlmTranscriptionGateway.class),
                    RegistryExport.of("llmSpeech", LlmSpeechGateway.class),
                    RegistryExport.of("llmChat", DefaultLlmChatGateway.class),
                    RegistryExport.of("taskQueue", LocalTaskQueue.class,
                            registry -> (LocalTaskQueue) registry.get(TaskQueue.class)).closedBy("close"),
                    RegistryExport.of("fileStore", FileStore.class),
                    RegistryExport.of("vectorStoreService", VectorStoreService.class),
                    // Reads answer only what the caller may read; writes are checked on the registry's store.
                    RegistryExport.of("workflowDataRepository", WorkflowDataRepository.class,
                            ReadCheckedWorkflowRepository::of),
                    RegistryExport.of("workflowInstanceRepository", WorkflowInstanceRepository.class));
        }
    }
}
