package ai.mindconnect.agent.quarkus.admin;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.namespace.BrandHostNamespaceResolver;
import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.AdminExtensionInput;
import ai.mindconnect.agent.admin.ui.AdminHost;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.AdminUiInput;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.ChatHistoryNavigation;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.agent.api.service.about.BuildInfo;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.registry.admin.ui.RegistryAdminUi;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.ChatHistorySource;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.ui.assets.SuiAssetRegistry;
import io.quarkus.arc.All;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import okhttp3.OkHttpClient;
import org.eclipse.microprofile.config.Config;

import java.util.List;
import java.util.Optional;

/** The {@link AdminUi} as a bean, built from the runtime and what this host knows about itself. */
@Singleton
public class AdminUiProducer {

    @Produces
    @Singleton
    BrandingProperties brandingProperties(Config config) {
        return new ConfiguredBranding(config).properties();
    }

    /** The address bar decides where the work happens, where a brand names its own namespace. */
    @Produces
    @Singleton
    BrandHostNamespaceResolver brandHostNamespaceResolver(BrandingProperties branding) {
        return new BrandHostNamespaceResolver(branding);
    }

    /** Sign-in is never required here: the host refuses to start where the configuration asks for it. */
    @Produces
    @Singleton
    AdminHost adminHost(LocalManagementRuntime runtime, BrandingProperties branding,
                        BrandHostNamespaceResolver hostNamespaceResolver, Config config, OkHttpClient httpClient) {
        var buildInfo = new BuildInfo(config.getOptionalValue("quarkus.application.version", String.class).orElse(null),
                null, null, null);
        return new AdminHost(branding, hostNamespaceResolver, buildInfo, AdminHost.SignIn.NONE,
                runtime.find(RegistryService.class).isPresent()
                        ? AdminHost.AgentRegistry.INSTALLED : AdminHost.AgentRegistry.ABSENT,
                httpClient);
    }

    /** The chats the side navigation lists; the chat's source is resolved on each page, the chat is built after the admin UI. */
    @Produces
    @Singleton
    ChatNavigation chatNavigation(Instance<ChatHistorySource> chatHistorySource, ScopeSupplier scope) {
        return new ChatHistoryNavigation(
                () -> chatHistorySource.isResolvable() ? Optional.of(chatHistorySource.get()) : Optional.empty(), scope);
    }

    @Produces
    @Singleton
    AdminExtensionInput adminExtensionInput(PluginRegistry registry, @All List<AdminMenuContribution> menuContributions,
                                            @All List<AdminEndpointContribution> endpointContributions,
                                            ChatNavigation chatNavigation) {
        return AdminExtensionInput.of(registry, Optional.of(SuiAssetRegistry.fromClasspath()), menuContributions,
                endpointContributions, chatNavigation);
    }

    @Produces
    @Singleton
    AdminUi adminUi(LocalManagementRuntime runtime, PluginRegistry registry, CurrentRequest request, AdminHost host,
                    AdminExtensionInput extensionInput) {
        return new AdminUi(AdminUiInput.of(runtime, registry, request, host, extensionInput));
    }

    void close(@Disposes AdminUi adminUi) {
        adminUi.close();
    }

    @Produces
    @Singleton
    AdminEndpointContribution registryScreens() {
        return runtime -> runtime.find(RegistryService.class).map(RegistryAdminUi::screens).orElse(List.of());
    }

    /** The admin UI is asked for when the hook runs: it is made of the runtime this plugin is installed in. */
    @Produces
    @Singleton
    Plugin namespaceSeedingOnFirstUse(Instance<AdminUi> adminUi) {
        return Plugin.before(RegistryHook.START, RegistryHook.preparing(
                () -> adminUi.get().installationAdminUi().namespaceSeeding().seedOnFirstUse()), Ordered.LAST + 2);
    }
}
