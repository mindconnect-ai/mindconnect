package ai.mindconnect.agent.starter.virtualenv;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.starter.session.SpringServiceBeanPlugin;
import ai.mindconnect.agent.starter.session.setting.PropertySetting;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tools.virtualenv.OnBehalfTokens;
import ai.mindconnect.agent.tools.virtualenv.VirtualEnvPlugin;
import ai.mindconnect.agent.tools.virtualenv.VirtualEnvWorkspaceProvider;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.setting.Setting;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.function.Function;

/**
 * With {@code mindconnect.virtual-env.client.url} set, the agent's file tools,
 * {@code bash} and {@code code_execute} work on the session's workspace on that
 * server instead of this machine. The keys, their defaults and what each decides
 * are the settings of {@link VirtualEnvPlugin}, which a host without Spring installs
 * instead; with {@code .issuer} set the public key of the on-behalf tokens is served
 * at {@value OnBehalfJwksController#PATH}.
 */
@AutoConfiguration
// Not @ConditionalOnProperty: an empty value from a placeholder like ${MC_VIRTUAL_ENV_URL:} counts as set there.
@ConditionalOnExpression("!'${mindconnect.virtual-env.client.url:}'.isBlank()")
public class VirtualEnvToolsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnExpression("!'${mindconnect.virtual-env.client.issuer:}'.isBlank()")
    public OnBehalfTokens virtualEnvOnBehalfTokens(Environment env) {
        return VirtualEnvPlugin.onBehalfTokens(settings(env)).orElseThrow();
    }

    @Bean
    @ConditionalOnMissingBean(WorkspaceProvider.class)
    public VirtualEnvWorkspaceProvider virtualEnvWorkspaceProvider(Environment env,
                                                                   ObjectProvider<OnBehalfTokens> onBehalf,
                                                                   ObjectProvider<ScopeSupplier> scopes,
                                                                   JsonMapperFactory json) {
        return VirtualEnvPlugin.workspaceProvider(settings(env), onBehalf.getIfAvailable(),
                scopes.getIfAvailable(), json);
    }

    /** The workspace provider as a service of the runtime, the application's own where it has one. */
    @Bean
    Plugin virtualEnvWorkspace(ApplicationContext context) {
        return new SpringServiceBeanPlugin("virtual-env-workspace", context, WorkspaceProvider.class);
    }

    /**
     * A deleted chat's workspace forgotten at once, where the workspaces are the virtual environment's; the
     * provider is looked up on deletion, as it is made from the runtime's own services.
     */
    @Bean
    Plugin virtualEnvSessionCleanup(ObjectProvider<VirtualEnvWorkspaceProvider> provider) {
        return Plugin.of("virtual-env-session-cleanup", registry -> registry.contribute(SessionCleanup.class,
                session -> provider.ifAvailable(workspaces -> workspaces.onDeleted(session))));
    }

    /** The plugin's settings as the runtime reads them: the property {@code mindconnect.<key>}, else the default. */
    private static Function<Setting<?>, Object> settings(Environment env) {
        return setting -> PropertySetting.read(env, setting);
    }

    /** The public key of the on-behalf tokens, where the server fetches it. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(name = "org.springframework.web.bind.annotation.RestController")
    // Not @ConditionalOnBean: a member class is processed before the outer class's own bean methods.
    @ConditionalOnExpression("!'${mindconnect.virtual-env.client.issuer:}'.isBlank()")
    static class Jwks {

        @Bean
        OnBehalfJwksController onBehalfJwksController(OnBehalfTokens tokens) {
            return new OnBehalfJwksController(tokens);
        }
    }
}
