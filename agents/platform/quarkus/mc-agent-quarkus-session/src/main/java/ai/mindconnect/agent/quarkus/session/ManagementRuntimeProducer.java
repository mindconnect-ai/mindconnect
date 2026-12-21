package ai.mindconnect.agent.quarkus.session;

import ai.mindconnect.agent.host.runtime.HostRuntime;
import ai.mindconnect.agent.host.runtime.HostSetting;
import ai.mindconnect.agent.host.runtime.ModelBundlePlugin;
import ai.mindconnect.agent.host.runtime.NamespaceScopePlugin;
import ai.mindconnect.agent.host.runtime.SignInOffAccess;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.arc.All;
import io.quarkus.arc.DefaultBean;
import io.vertx.ext.web.Router;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.interceptor.Interceptor;
import org.eclipse.microprofile.config.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;

/**
 * Builds the one {@link LocalManagementRuntime} of the application from its configuration and hands
 * the application its beans: the runtime, its {@link PluginRegistry}, the scope supplier and the
 * runtime's JSON mapper. The one way in for the application's own services is a {@link Plugin} bean,
 * installed after the built-in ones.
 */
@Singleton
public class ManagementRuntimeProducer {

    private static final Logger log = LoggerFactory.getLogger(ManagementRuntimeProducer.class);

    @Produces
    @Singleton
    SettingSource settingSource(Config config) {
        return new ConfigSettingSource(config);
    }

    /**
     * One namespace, the configured one, whose system acts where nothing is bound; a server that
     * binds a scope per request declares its own, strict supplier and this one steps back.
     */
    @Produces
    @Singleton
    @DefaultBean
    ThreadBoundScopeSupplier scopeSupplier(SettingSource settingSource) {
        return HostRuntime.homeScope(settingSource);
    }

    /** Installed, not started: {@link #start} starts it once the application's beans are made. */
    @Produces
    @Singleton
    LocalManagementRuntime managementRuntime(SettingSource settingSource, ThreadBoundScopeSupplier scope,
                                             @All List<Plugin> more) {
        ManagementRuntimeBuilder builder = HostRuntime.builder(scope, settingSource)
                .plugin(new ModelBundlePlugin(), new NamespaceScopePlugin());
        SignInOffAccess.addTo(builder, settingSource);
        more.forEach(builder::plugin);
        LocalManagementRuntime runtime = builder.install();
        log.info("Agent runtime built: persistence {}, namespace {}",
                HostSetting.persistence(settingSource).name().toLowerCase(Locale.ROOT),
                scope.home().map(home -> home.namespace().value()).orElse("per call"));
        return runtime;
    }

    void close(@Disposes LocalManagementRuntime runtime) {
        runtime.close();
    }

    /** The registry the runtime's plugins were installed in; the runtime starts and closes it. */
    @Produces
    @Singleton
    PluginRegistry pluginRegistry(LocalManagementRuntime runtime) {
        return runtime.get(PluginRegistry.class);
    }

    /** The runtime's mapper, so what goes over the wire is written the way the runtime's stores write it. */
    @Produces
    @Singleton
    @DefaultBean
    ObjectMapper objectMapper(PluginRegistry registry) {
        return registry.get(ObjectMapper.class);
    }

    @Produces
    @Singleton
    JsonMapperFactory jsonMapperFactory(PluginRegistry registry) {
        return registry.get(JsonMapperFactory.class);
    }

    /**
     * The runtime's start: its plugins prepare, the data is migrated, the tools are bound. Quarkus
     * hands out its HTTP router before the server listens, and this observes it last, so every bean
     * that mounts routes is made by then and no request meets a runtime that has not started.
     */
    void start(@Observes @Priority(Interceptor.Priority.LIBRARY_AFTER + 1000) Router httpRouter,
               LocalManagementRuntime runtime) {
        runtime.start();
    }
}
