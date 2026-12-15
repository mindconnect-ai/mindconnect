package ai.mindconnect.agent.admin.ui.rest;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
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
import ai.mindconnect.agent.admin.ui.common.CsrfFormToken;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.ui.assets.SuiAssetRegistry;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;

/**
 * Admin UI: builds the one {@link AdminUi} from the management runtime and what only this Spring host knows, and
 * hands Spring what Spring calls of it: the router's screens, filters, request values and SPA shell, the seeding
 * once every bean is there, and what the chat and the workflow screens, modules that cannot see the {@link AdminUi},
 * take from it. Found by component scanning, so extension auto-configurations can ask for the {@link AdminUi}.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiConfig {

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
                    ObjectProvider<AdminEndpointContribution> endpointContributions) {
        return SpringAdminHost.adminUi(runtime, registry,
                SpringAdminHost.host(runtime, branding, hostNamespaceResolver, SpringAdminHost.buildInfo(build, git),
                        environment, httpClient),
                SpringAdminHost.extensionInput(registry, assetRegistry, menuContributions, endpointContributions));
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
    UiEndpointFilter adminLayout(AdminUi adminUi) {
        return AdminScreens.adminLayout(adminUi);
    }

    @Bean
    UiEndpointFilter forgetSessionNamespaceAfterSwitch() {
        return NamespaceSwitch.forgetSessionNamespaceAfterSwitch();
    }

    @Bean
    UiRouterCustomizer adminEndpoints(AdminUi adminUi, ObjectProvider<UiEndpointFilter> endpointFilters) {
        return AdminScreens.endpointsWithRefusals(adminUi, endpointFilters);
    }

    @Bean
    UiAppShell spaShell(AdminUi adminUi) {
        return (request, page) -> UiResponse.html(adminUi.brandedDocuments().index(request.host()));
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
    AdminChatHost adminChatHost(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatHost();
    }

    @Bean
    public static WorkflowAccessDialog workflowAccessDialog() {
        return new WorkflowAccessDialog(AccessUiService.API + "/workflows");
    }
}
