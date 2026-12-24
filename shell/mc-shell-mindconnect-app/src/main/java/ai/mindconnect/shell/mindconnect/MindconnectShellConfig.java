package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.chat.AdminChatConnectionSource;
import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.namespace.BrandHostNamespaceResolver;
import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.AdminExtensionInput;
import ai.mindconnect.agent.admin.ui.AdminHost;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.AdminUiInput;
import ai.mindconnect.agent.admin.ui.common.CsrfFormToken;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.rest.ChatNavigationConfig;
import ai.mindconnect.agent.admin.ui.rest.web.ServletAdminRequest;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.agent.admin.ui.shell.EntryUiService;
import ai.mindconnect.agent.chat.UiEndpointFilterSelection;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.security.ApiAuthentication;
import ai.mindconnect.agent.security.UserRecorder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.ui.shared.UiEndpointObjectBinder;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.frame.Shell;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import ai.mindconnect.shell.identity.ShellUserService;
import ai.mindconnect.shell.starter.ShellApiAuthentication;
import ai.mindconnect.shell.starter.ShellSecurityCustomizer;
import ai.mindconnect.ui.assets.SuiAssetRegistry;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUi;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.web.csrf.CsrfToken;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * mindconnect in the shell: the admin UI and the chat are built as the admin application builds them, but their
 * screens are mounted inside the shell's frame, the shell's people and API tokens are mindconnect's, and what
 * mindconnect needs of security is added to the shell's chains. Sign-in, the document and the frame are the
 * shell's; nothing here knows how they are made.
 */
@Configuration(proxyBeanMethods = false)
@Import(ChatNavigationConfig.class)
class MindconnectShellConfig {

    @Bean
    ShellModule mindconnectShellModule(ObjectProvider<AdminUi> adminUi) {
        return new MindconnectShellModule(() -> adminUi.getObject().shellAdminUi().adminLayoutFactory());
    }

    @Bean
    ShellUserService shellUserService(LocalManagementRuntime runtime) {
        return new MindconnectShellUserService(runtime.userService());
    }

    @Bean
    ShellApiTokenService shellApiTokenService(LocalManagementRuntime runtime) {
        return new MindconnectShellApiTokenService(runtime.get(ApiTokenService.class), runtime.userService());
    }

    @Bean
    ShellSecurityCustomizer mindconnectShellSecurity(UserRecorder recorder, AdminUi adminUi) {
        return new MindconnectShellSecurity(recorder, adminUi.namespaceOnboarding());
    }

    /** Personal API tokens and access tokens of the provider, as mindconnect's REST API takes them anywhere. */
    @Bean
    ShellApiAuthentication mindconnectApiAuthentication(ApiAuthentication authentication) {
        return authentication::apply;
    }

    @Bean
    @ConfigurationProperties(prefix = "mindconnect.branding")
    BrandingProperties brandingProperties() {
        return new BrandingProperties();
    }

    @Bean
    BrandHostNamespaceResolver brandHostNamespaceResolver(BrandingProperties branding) {
        return new BrandHostNamespaceResolver(branding);
    }

    @Bean
    OkHttpClient okHttpClient() {
        // No read timeout: a model's answer is a stream that may pause for as long as the model thinks.
        return new OkHttpClient.Builder().connectTimeout(Duration.ofSeconds(30)).readTimeout(Duration.ZERO)
                .writeTimeout(Duration.ofSeconds(30)).build();
    }

    @Bean
    SecretCipher secretCipher(@Value("${mindconnect.encryption.secret-key}") String secretKey) {
        return new SecretCipher(secretKey);
    }

    @Bean(destroyMethod = "close")
    AdminUi adminUi(LocalManagementRuntime runtime, PluginRegistry registry, BrandingProperties branding,
                    BrandHostNamespaceResolver hostNamespaceResolver, OkHttpClient httpClient,
                    @Value("${shell.auth.enabled:false}") boolean signIn,
                    ObjectProvider<SuiAssetRegistry> assetRegistry,
                    ObjectProvider<AdminMenuContribution> menuContributions,
                    ObjectProvider<AdminEndpointContribution> endpointContributions, ChatNavigation chatNavigation) {
        AdminHost host = new AdminHost(branding, hostNamespaceResolver, new BuildInfo(null, null, null, null),
                signIn ? AdminHost.SignIn.REQUIRED : AdminHost.SignIn.NONE,
                runtime.find(RegistryService.class).isPresent()
                        ? AdminHost.AgentRegistry.INSTALLED : AdminHost.AgentRegistry.ABSENT,
                httpClient);
        return new AdminUi(AdminUiInput.of(runtime, registry, new ServletAdminRequest(), host,
                AdminExtensionInput.of(registry, Optional.ofNullable(assetRegistry.getIfAvailable()),
                        menuContributions.orderedStream().toList(), endpointContributions.orderedStream().toList(),
                        chatNavigation)));
    }

    /** The workflow screens beside the admin's own, as in the admin application. */
    @Bean
    AdminEndpointContribution workflowScreens(ObjectProvider<WorkflowAdminUi> workflowAdminUi) {
        return runtime -> workflowAdminUi.stream().findFirst().map(WorkflowAdminUi::endpoints).orElse(List.of());
    }

    @Bean
    static WorkflowAccessDialog workflowAccessDialog() {
        return new WorkflowAccessDialog(AccessUiService.API + "/workflows");
    }

    /**
     * The admin's screens inside the shell's frame, where the admin application puts its own layout. The entry
     * screen stays out: where a browser lands first is the shell's to say.
     */
    @Bean
    UiRouterCustomizer adminScreensInTheShell(AdminUi adminUi, Shell shell,
                                             ObjectProvider<UiEndpointFilter> endpointFilters) {
        return router -> {
            List<Object> screens = adminUi.endpoints().stream()
                    .filter(endpoint -> !(endpoint instanceof EntryUiService)).toList();
            UiEndpointObjectBinder.bind(router, screens, type -> {
                List<UiFilter> filters = new ArrayList<>(AdminUi.isScreen(type) ? List.of(shell.frame()) : List.of());
                filters.addAll(UiEndpointFilterSelection.filtersAround(endpointFilters).apply(type));
                return filters;
            });
            AdminUi.answerRefusals(router);
        };
    }

    /** The chat's screens inside the shell's frame; what a chat links to in the admin stays the admin's. */
    @Bean
    AdminChatHost chatInTheShell(Shell shell) {
        return new AdminChatHost(shell.frame());
    }

    @Bean
    AdminChatConnectionSource adminChatConnectionSource(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatConnectionSource();
    }

    @Bean
    UiRequestCustomizer formTokenOfTheRequest() {
        return (http, request) -> request.value(CsrfFormToken.class,
                () -> http.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token
                        ? new CsrfFormToken(token.getParameterName(), token.getToken()) : null);
    }

    /** The agents and LLM configs mindconnect bundles, in the namespace the host starts with. */
    @Bean
    ApplicationRunner mindconnectSeeding(AdminUi adminUi, ThreadBoundScopeSupplier scope, PluginRegistry registry) {
        Namespace namespace = new Namespace(registry.getSetting(SharedSetting.NAMESPACE));
        return arguments -> StartupScope.run(scope, namespace,
                () -> adminUi.installationAdminUi().namespaceSeeding().ensure(namespace));
    }
}
