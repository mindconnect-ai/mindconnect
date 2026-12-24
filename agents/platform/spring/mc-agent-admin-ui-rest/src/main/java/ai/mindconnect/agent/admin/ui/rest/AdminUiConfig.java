package ai.mindconnect.agent.admin.ui.rest;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;

import okhttp3.OkHttpClient;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.chat.AdminChatConnectionSource;
import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.namespace.BrandHostNamespaceResolver;
import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.chat.UiEndpointFilterSelection;
import ai.mindconnect.agent.admin.ui.common.CsrfFormToken;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.ui.assets.SuiAssetRegistry;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUi;

/**
 * Admin UI: builds the one {@link AdminUi} from the management runtime and what only this Spring host knows, and
 * hands Spring what Spring calls of it: {@link AdminUi#mountOn} inside the endpoint filter beans, the request values
 * and the SPA shell bean the shell advice of the annotated controllers reads, the seeding
 * once every bean is there, what the chat, a module that cannot see the {@link AdminUi}, takes from it, and the
 * workflow screens as a contribution to it. Found by component scanning, so extension auto-configurations can ask for the {@link AdminUi}.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiConfig {

    /**
     * Set by a host whose app shell frames the screens: the admin layout, the document and the mounting of the
     * screens are then that host's, and the three beans that do it here stay away.
     */
    public static final String FRAMED_BY_A_SHELL = "shell.enabled";


    @Bean
    @ConfigurationProperties(prefix = "mindconnect.branding")
    BrandingProperties brandingProperties() {
        return new BrandingProperties();
    }

    /**
     * Which namespace a brand's address stands for: the scope binding filter of the namespace starter finds it as
     * a bean, the admin UI gets the same one through its host. Without the bean the filter knows no brand.
     */
    @Bean
    BrandHostNamespaceResolver brandHostNamespaceResolver(BrandingProperties branding) {
        return new BrandHostNamespaceResolver(branding);
    }

    @Bean(destroyMethod = "close")
    AdminUi adminUi(LocalManagementRuntime runtime, PluginRegistry registry, BrandingProperties branding,
                    BrandHostNamespaceResolver hostNamespaceResolver, Optional<BuildProperties> build,
                    Optional<GitProperties> git, Environment environment, OkHttpClient httpClient,
                    ObjectProvider<SuiAssetRegistry> assetRegistry,
                    ObjectProvider<AdminMenuContribution> menuContributions,
                    ObjectProvider<AdminEndpointContribution> endpointContributions,
                    ChatNavigation chatNavigation) {
        return SpringAdminHost.adminUi(runtime, registry,
                SpringAdminHost.host(runtime, branding, hostNamespaceResolver, SpringAdminHost.buildInfo(build, git),
                        environment, httpClient),
                SpringAdminHost.extensionInput(registry, assetRegistry, menuContributions, endpointContributions,
                        chatNavigation));
    }

    @Bean
    UiRequestCustomizer formTokenAndSignInOfTheRequest() {
        return (http, request) -> {
            request.value(CsrfFormToken.class, () -> http.getAttribute(CsrfToken.class.getName())
                    instanceof CsrfToken token ? new CsrfFormToken(token.getParameterName(), token.getToken()) : null);
            if (http.getUserPrincipal() instanceof Authentication signedIn
                    && signedIn.getPrincipal() instanceof OidcUser user) {
                request.value(ProfileUiService.SIGN_IN_NAME, user.getFullName());
                request.value(ProfileUiService.SIGN_IN_EMAIL, user.getEmail());
            }
        };
    }

    @Bean
    UiEndpointFilter forgetSessionNamespaceAfterSwitch() {
        return NamespaceSwitch.forgetSessionNamespaceAfterSwitch();
    }

    @Bean
    @ConditionalOnProperty(name = FRAMED_BY_A_SHELL, havingValue = "false", matchIfMissing = true)
    UiRouterCustomizer adminEndpoints(AdminUi adminUi, ObjectProvider<UiEndpointFilter> endpointFilters) {
        return router -> adminUi.mountOn(router, UiEndpointFilterSelection.filtersAround(endpointFilters));
    }

    @Bean
    @ConditionalOnProperty(name = FRAMED_BY_A_SHELL, havingValue = "false", matchIfMissing = true)
    UiAppShell spaShell(AdminUi adminUi) {
        return adminUi.appShell();
    }

    /** As the runtime prepares, after the migrations: a namespace is seeded once its data is migrated. */
    @Bean
    Plugin namespaceSeedingOnFirstUse(ObjectProvider<AdminUi> adminUi) {
        return Plugin.before(RegistryHook.START, RegistryHook.preparing(
                () -> SpringAdminHost.seedNamespacesOnFirstUse(adminUi.getObject())), Ordered.LAST + 2);
    }

    @Bean
    AdminChatConnectionSource adminChatConnectionSource(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatConnectionSource();
    }

    @Bean
    @ConditionalOnProperty(name = FRAMED_BY_A_SHELL, havingValue = "false", matchIfMissing = true)
    AdminChatHost adminChatHost(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatHost();
    }

    /** The workflow screens beside the admin's own, where the host has the workflow admin. */
    @Bean
    AdminEndpointContribution workflowScreens(ObjectProvider<WorkflowAdminUi> workflowAdminUi) {
        return runtime -> workflowAdminUi.stream().findFirst().map(WorkflowAdminUi::endpoints).orElse(List.of());
    }

    @Bean
    public static WorkflowAccessDialog workflowAccessDialog() {
        return new WorkflowAccessDialog(AccessUiService.API + "/workflows");
    }
}
