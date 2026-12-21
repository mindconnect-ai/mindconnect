package ai.mindconnect.agent.starter.session;

import java.util.Locale;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.host.runtime.ModelBundlePlugin;
import ai.mindconnect.agent.host.runtime.NamespaceScopePlugin;
import ai.mindconnect.agent.host.runtime.SignInOffAccess;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.starter.session.setting.ConditionalOnPersistence;
import ai.mindconnect.agent.starter.session.setting.PropertySetting;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * Builds the one {@link LocalManagementRuntime} of the application from its settings and hands the application
 * its three beans: the {@link LocalManagementRuntime}, the {@link PluginRegistry} and the scope supplier. Every
 * service of the runtime is asked of them, {@code runtime.get(X.class)}; beside them the runtime's mapper, under
 * the name {@value #OBJECT_MAPPER} and only for whoever asks by that name, and, under Postgres, the pool. The
 * application's {@link ObjectMapper} stays the application's: Spring Boot's, made as {@code spring.jackson.*}
 * says, or one of its own; the starter's controllers and converters write with the runtime's, so what goes over
 * the wire is the same whatever the application sets.
 *
 * <p>What the runtime is made of is said once, in {@link #managementRuntime}; the stores follow
 * {@code mindconnect.persistence.kind} ({@code file}, the default, {@code postgres} or {@code memory}; formerly
 * {@code mindconnect.persistence}), each store found on the class path choosing itself, so one may differ
 * ({@code mindconnect.persistence.llm-traces.kind}). The one way in for the application's own services is a
 * {@link Plugin} bean, installed after the built-in ones: one that provides a {@code DataSource} or an
 * {@code EnvVarResolver}, or contributes an {@link LlmModelProvider} a config of the properties may name and an
 * {@link LlmModelBundle} that serves its chat model.
 */
@AutoConfiguration(
        // After Spring Boot's mapper, which stays the application's: the runtime's must not make it back off.
        afterName = "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration")
public class SessionAutoConfiguration {

    /**
     * The bean name of the runtime's mapper. Not a default candidate: an injection point of type
     * {@link ObjectMapper} gets the application's, one with {@code @Qualifier(OBJECT_MAPPER)} the runtime's.
     */
    public static final String OBJECT_MAPPER = "mindconnectObjectMapper";

    private static final Logger log = LoggerFactory.getLogger(SessionAutoConfiguration.class);

    /**
     * The runtime's scope supplier, decided here alone: strict where a {@link StrictScope} bean says so (the
     * namespace starter's, for a server), else one namespace, {@code mindconnect.namespace}, whose system acts
     * where nothing is bound. The runtime is built with it, so it is the runtime's one.
     */
    @Bean
    @ConditionalOnMissingBean(ScopeSupplier.class)
    ThreadBoundScopeSupplier scopeSupplier(Environment environment, ObjectProvider<StrictScope> strict) {
        if (strict.getIfAvailable() != null) {
            return ScopeSupplier.strict();
        }
        return ScopeSupplier.withHome(new Namespace(PropertySetting.read(environment, SharedSetting.NAMESPACE)));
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
                                             ObjectProvider<JsonMapperCustomizer> json, ObjectProvider<StrictScope> strict,
                                             ObjectProvider<ManagementRuntimeBuilderCustomizer> customizers) {
        if (strict.getIfAvailable() != null && scope.home().isPresent()) {
            throw new IllegalStateException("A StrictScope bean (the namespace starter's) makes the runtime's scope "
                    + "strict, but the application's ScopeSupplier bean has a home namespace: declare it strict, "
                    + "ScopeSupplier.strict(), or leave it to the starter");
        }
        var builder = new ManagementRuntimeBuilder().scope(scope)
                // A plugin's setting is the application's property of that name under mindconnect.
                .settingSource(PropertySetting.source(environment))
                .dataDirectory(PropertySetting.read(environment, InstallationSetting.DATA_DIRECTORY))
                .userHomes()
                .plugin(Plugin.of("spring-json-mapper-customizers", registry -> json.orderedStream()
                                .forEach(customizer -> registry.contribute(JsonMapperCustomizer.class, customizer))),
                        new SpringPropertyLlmConfigPlugin(environment),
                        new ModelBundlePlugin(),
                        // The namespace the LLM configs and workflows are kept in.
                        new NamespaceScopePlugin(),
                        // The tools, rules, skills and agents the application declares as beans.
                        new SpringAgentBeanPlugin(context));
        SignInOffAccess.addTo(builder, PropertySetting.source(environment));
        more.orderedStream().forEach(builder::plugin);
        LlmConfigPropertyReader.defaultConfig(environment, LlmConfigPropertyReader.names(environment)).ifPresent(builder::defaultModel);
        customizers.orderedStream().forEach(customizer -> customizer.customize(builder));

        // Installed, not started: runtimeStart starts it once every bean is made.
        LocalManagementRuntime runtime = builder.install();
        Persistence persistence = runtime.get(SettingService.class).get(PersistenceSetting.class).kind();
        log.info("Agent runtime built: persistence {}, namespace {}", persistence.name().toLowerCase(Locale.ROOT),
                scope.home().map(home -> home.namespace().value()).orElse("per call"));
        return runtime;
    }

    /** The registry the runtime's plugins were installed in; the runtime starts and closes it. */
    @Bean(destroyMethod = "")
    PluginRegistry pluginRegistry(LocalManagementRuntime runtime) {
        return runtime.get(PluginRegistry.class);
    }

    /**
     * The runtime's start, once every bean is made — its plugins prepare, the data is migrated, the tools are
     * bound — then the turns an earlier process left run; before any lifecycle bean starts, so before the web
     * server takes a request. A failed start fails the context, which closes the runtime.
     */
    @Bean
    SmartInitializingSingleton runtimeStart(LocalManagementRuntime runtime) {
        return runtime::start;
    }

    /**
     * The runtime's mapper, built from the modules the plugins contribute, as the application's
     * {@link JsonMapperCustomizer}s say; neither Spring Boot's mapper nor {@code spring.jackson.*} change it.
     */
    @Bean(name = OBJECT_MAPPER, defaultCandidate = false)
    ObjectMapper mindconnectObjectMapper(PluginRegistry registry) {
        return registry.get(ObjectMapper.class);
    }

    /** The runtime's mappers, for what Spring serves as JSON beside the mapper. */
    @Bean
    JsonMapperFactory jsonMapperFactory(PluginRegistry registry) {
        return registry.get(JsonMapperFactory.class);
    }

    /**
     * Under Postgres the runtime's data source, which the application shares — its pool, or the one a plugin
     * of the application provides; a {@link DataSource} bean of the application's own stays the application's.
     * The runtime closes its pool.
     */
    @Bean(destroyMethod = "")
    @ConditionalOnPersistence(Persistence.POSTGRES)
    @ConditionalOnMissingBean(DataSource.class)
    DataSource mindconnectDataSource(PluginRegistry registry) {
        return registry.get(DataSource.class);
    }
}
