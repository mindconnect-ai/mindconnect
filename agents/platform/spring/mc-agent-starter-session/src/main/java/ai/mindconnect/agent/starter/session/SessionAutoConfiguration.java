package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.Locale;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.starter.session.setting.ConditionalOnPersistence;
import ai.mindconnect.agent.starter.session.setting.PropertySetting;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * Builds the one {@link LocalManagementRuntime} of the application from its settings and hands the application
 * its three beans: the {@link LocalManagementRuntime}, the {@link PluginRegistry} and the scope supplier. Every
 * service of the runtime is asked of them, {@code runtime.get(X.class)}; beside them only Spring's mapper and,
 * under Postgres, the pool are the runtime's own, because Spring itself wants them.
 *
 * <p>What the runtime is made of is said once, in {@link #managementRuntime}; the stores follow
 * {@code mindconnect.persistence.kind} ({@code file}, the default, {@code postgres} or {@code memory}; formerly
 * {@code mindconnect.persistence}), each store found on the class path choosing itself, so one may differ
 * ({@code mindconnect.persistence.llm-traces.kind}); every {@link Plugin} bean of the application is installed
 * after the built-in ones. A {@link DataSource} or an {@link EnvVarResolver} of the application's own is the
 * runtime's. A provider of the application's own is an {@link LlmModelProvider} bean, which a config of the
 * properties may name, and an {@link LlmModelBundle} bean that serves its chat model.
 */
@AutoConfiguration(
        // Its strict scope supplier is the one: this one's backs off.
        afterName = "ai.mindconnect.agent.starter.namespace.NamespaceAutoConfiguration",
        // Spring Boot makes an ObjectMapper of its own unless there is one: the runtime's is.
        beforeName = "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration")
public class SessionAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SessionAutoConfiguration.class);
    /** Named, not referenced: where a request names its namespace, the namespaces are the runtime's. */
    private static final String NAMESPACE_STARTER = "ai.mindconnect.agent.starter.namespace.NamespaceAutoConfiguration";

    /**
     * The runtime's scope supplier, for an application without the namespace starter: one namespace,
     * whose system acts where nothing is bound. The runtime is built with it, so it is the runtime's one.
     */
    @Bean
    @ConditionalOnMissingBean(ScopeSupplier.class)
    ThreadBoundScopeSupplier scopeSupplier(Environment environment) {
        return ScopeSupplier.withHome(new Namespace(PropertySetting.read(environment, SharedSetting.NAMESPACE)));
    }

    /**
     * A data source of the application's own — the one, or the primary one — is the runtime's; else the
     * runtime makes its pool. Declared before {@link #mindconnectDataSource}: a bean condition sees only what
     * is defined before it, so the runtime's own pool never counts as the application's.
     */
    @Bean
    @ConditionalOnSingleCandidate(DataSource.class)
    HostBean<DataSource> applicationDataSource(DataSource dataSource) {
        return new HostBean<>(DataSource.class, dataSource);
    }

    /** A resolver of the application's own wins; else the sources the plugins contribute. */
    @Bean
    @ConditionalOnSingleCandidate(EnvVarResolver.class)
    HostBean<EnvVarResolver> applicationEnvVarResolver(EnvVarResolver resolver) {
        return new HostBean<>(EnvVarResolver.class, resolver);
    }

    /**
     * The management runtime, closed with the context, which closes the registry. Its services act for the
     * scope of the calling thread: in a web request the one the server's filter bound, else the runtime's own.
     * A host may define its own.
     */
    @Bean
    @ConditionalOnMissingBean(LocalManagementRuntime.class)
    LocalManagementRuntime managementRuntime(Environment environment, ApplicationContext context,
                                             ThreadBoundScopeSupplier scope, ObjectProvider<Plugin> more,
                                             ObjectProvider<JsonMapperCustomizer> json, ObjectProvider<HostBean<?>> hostBeans) {
        PluginRegistry registry = new DefaultPluginRegistry();
        // A plugin's setting is the application's property of that name under mindconnect — there before
        // any plugin is installed, so one may read its settings while it installs.
        registry.provide(SettingSource.class, () -> PropertySetting.source(environment));
        // The LLM configs of the properties, read beside the stored ones; read at once, so a wrong one stops the start.
        List<LlmConfig> configured = LlmConfigPropertyReader.read(environment,
                context.getBeanProvider(LlmModelProvider.class).orderedStream().toArray(LlmModelProvider[]::new));
        // Before the runtime's own: the application's services, and the namespace the LLM configs and workflows are kept in.
        registry.install(new ApplicationPlugin(context, configured, json.orderedStream().toList(),
                hostBeans.orderedStream().toList()));
        registry.install(new NamespaceScopePlugin());

        var builder = new ManagementRuntimeBuilder().registry(registry).scope(scope)
                .dataDirectory(registry.setting(InstallationSetting.DATA_DIRECTORY))
                // The tools bind once the context is up — see RuntimeStart — not while the runtime is built inside it.
                .setting(ToolRegistryPlugin.WARM_UP_AT_START, false)
                // Nor do turns an earlier process left run before.
                .workLater()
                .userHomes()
                // The task queue is where mindconnect.task-queue.persistence says, in memory unless set,
                // whatever the persistence; the queue of that kind chooses itself and is closed with the runtime.
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, registry.setting(InstallationSetting.TASK_QUEUE_PERSISTENCE));
        SignInOffAccess.addTo(builder, environment);
        more.orderedStream().forEach(builder::plugin);
        new ApplicationPartReader(context).readInto(builder);
        LlmConfigPropertyReader.defaultConfig(environment, configured).ifPresent(builder::defaultModel);

        // Built in mindconnect.namespace; each namespace's data migrated when it is first used,
        // unless mindconnect.migrations.enabled says otherwise.
        LocalManagementRuntime runtime = builder.build();
        Persistence persistence = registry.get(SettingService.class).get(PersistenceSetting.class).kind();
        log.info("Agent runtime built: persistence {}, namespace {}", persistence.name().toLowerCase(Locale.ROOT),
                scope.home().isEmpty() ? "per call" : PropertySetting.read(environment, SharedSetting.NAMESPACE));
        return runtime;
    }

    /** The registry the runtime's plugins were installed in, started; the runtime closes it. */
    @Bean(destroyMethod = "")
    PluginRegistry pluginRegistry(LocalManagementRuntime runtime) {
        return runtime.get(PluginRegistry.class);
    }

    /**
     * The runtime's work, once the context is up: see {@link RuntimeStart}. Its namespaces are the runtime's
     * where the namespace starter is there, the start-up namespace alone otherwise.
     */
    @Bean
    RuntimeStart runtimeStart(PluginRegistry registry, ScopeSupplier scope, Environment environment,
                              ApplicationContext context, ObjectProvider<SecretCipher> encryption) {
        return new RuntimeStart(registry, scope, new Namespace(PropertySetting.read(environment, SharedSetting.NAMESPACE)),
                encryption, ClassUtils.isPresent(NAMESPACE_STARTER, context.getClassLoader()));
    }

    /** Spring's mapper is the runtime's: built from the modules the plugins contribute, as the application's customizers say. */
    @Bean
    ObjectMapper objectMapper(PluginRegistry registry) {
        return registry.get(ObjectMapper.class);
    }

    /** The runtime's mappers, for what Spring serves as JSON beside the mapper. */
    @Bean
    JsonMapperFactory jsonMapperFactory(PluginRegistry registry) {
        return registry.get(JsonMapperFactory.class);
    }

    /**
     * Under Postgres the runtime's pool, which the application shares; a {@link DataSource} of the
     * application's own is the runtime's instead. The runtime closes its pool.
     */
    @Bean(destroyMethod = "")
    @ConditionalOnPersistence(Persistence.POSTGRES)
    @ConditionalOnMissingBean(DataSource.class)
    DataSource mindconnectDataSource(PluginRegistry registry) {
        return registry.get(DataSource.class);
    }
}
