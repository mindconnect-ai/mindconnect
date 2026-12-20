package ai.mindconnect.agent.admin.ui.rest;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.core.env.Environment;

import okhttp3.OkHttpClient;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.namespace.BrandHostNamespaceResolver;
import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.AdminExtensionInput;
import ai.mindconnect.agent.admin.ui.AdminHost;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.AdminUiInput;
import ai.mindconnect.agent.admin.ui.rest.web.ServletAdminRequest;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.assets.SuiAssetRegistry;

/**
 * Admin UI in a Spring host: what only this host knows (branding, build, sign-in, request, the screens of the
 * modules on the classpath) put together with the management runtime into the one {@link AdminUi}.
 */
final class SpringAdminHost {

    private SpringAdminHost() {
    }

    static AdminUi adminUi(LocalManagementRuntime runtime, PluginRegistry registry, AdminHost host,
                           AdminExtensionInput extensionInput) {
        return new AdminUi(new AdminUiInput(runtime, ReadCheckedLlmConfigService.of(registry),
                ReadCheckedWorkflowRepository.of(registry),
                new ServletAdminRequest(),
                () -> registry.all(PluginTool.class), host, extensionInput));
    }

    static AdminHost host(LocalManagementRuntime runtime, BrandingProperties branding,
                          BrandHostNamespaceResolver hostNamespaceResolver, BuildInfo buildInfo,
                          Environment environment, OkHttpClient httpClient) {
        return new AdminHost(branding, hostNamespaceResolver, buildInfo,
                environment.getProperty("mindconnect.auth.enabled", Boolean.class, false)
                        ? AdminHost.SignIn.REQUIRED : AdminHost.SignIn.NONE,
                runtime.find(RegistryService.class).isPresent()
                        ? AdminHost.AgentRegistry.INSTALLED : AdminHost.AgentRegistry.ABSENT,
                httpClient);
    }

    static AdminExtensionInput extensionInput(PluginRegistry registry, ObjectProvider<SuiAssetRegistry> assetRegistry,
                                              ObjectProvider<AdminMenuContribution> menuContributions,
                                              ObjectProvider<AdminEndpointContribution> endpointContributions,
                                              ChatNavigation chatNavigation) {
        return new AdminExtensionInput(Optional.ofNullable(assetRegistry.getIfAvailable()),
                registry.find(ExtensionAudit.class).orElseGet(ExtensionAudit::clean),
                registry.find(ContributionChecker.class), menuContributions.orderedStream().toList(),
                endpointContributions.orderedStream().toList(), chatNavigation);
    }

    static void seedNamespacesOnFirstUse(AdminUi adminUi) {
        adminUi.installationAdminUi().namespaceSeeding().seedOnFirstUse();
    }

    static BuildInfo buildInfo(Optional<BuildProperties> build, Optional<GitProperties> git) {
        return new BuildInfo(build.map(BuildProperties::getVersion).orElse(null),
                build.map(BuildProperties::getTime).orElse(null),
                git.map(GitProperties::getShortCommitId).orElse(null),
                git.map(GitProperties::getBranch).orElse(null));
    }
}
