package ai.mindconnect.agent.admin.ui.rest;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.info.GitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.assets.SuiAssetRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Admin UI: builds the one {@link AdminUi} from the management runtime and what only this Spring host knows
 * (branding, build, request, the beans the runtime does not hold, the screens of the modules on the classpath); the
 * configs beside it hand to Spring what Spring calls. All are found by component scanning, so extension
 * auto-configurations can ask for the {@link AdminUi}.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiConfig {

    @Bean
    @ConfigurationProperties(prefix = "mindconnect.branding")
    BrandingProperties brandingProperties() {
        return new BrandingProperties();
    }

    @Bean(destroyMethod = "close")
    AdminUi adminUi(LocalManagementRuntime runtime, LlmConfigService llmConfigService,
                    WorkflowDataRepository workflowDataRepository,
                    PluginRegistry registry, BrandingProperties branding, Optional<BuildProperties> build,
                    Optional<GitProperties> git, Environment environment, OkHttpClient httpClient,
                    ObjectProvider<SuiAssetRegistry> assetRegistry, ObjectProvider<ExtensionAudit> extensionAudit,
                    ObjectProvider<ContributionChecker> contributionChecker,
                    ObjectProvider<AdminMenuContribution> menuContributions,
                    ObjectProvider<AdminEndpointContribution> endpointContributions) {
        AdminHost host = new AdminHost(branding, new BrandHostNamespaceResolver(branding), buildInfo(build, git),
                environment.getProperty("mindconnect.auth.enabled", Boolean.class, false)
                        ? AdminHost.SignIn.REQUIRED : AdminHost.SignIn.NONE,
                runtime.find(RegistryService.class).isPresent()
                        ? AdminHost.AgentRegistry.INSTALLED : AdminHost.AgentRegistry.ABSENT,
                httpClient, InitialDataPatternResolver::resolve);
        AdminExtensionInput extensionInput = new AdminExtensionInput(Optional.ofNullable(assetRegistry.getIfAvailable()),
                extensionAudit.getIfAvailable(ExtensionAudit::clean),
                Optional.ofNullable(contributionChecker.getIfAvailable()), menuContributions.orderedStream().toList(),
                endpointContributions.orderedStream().toList());
        return new AdminUi(new AdminUiInput(runtime, llmConfigService, workflowDataRepository,
                new ServletAdminRequest(),
                () -> registry.all(PluginTool.class), host, extensionInput));
    }

    private static BuildInfo buildInfo(Optional<BuildProperties> build, Optional<GitProperties> git) {
        return new BuildInfo(build.map(BuildProperties::getVersion).orElse(null),
                build.map(BuildProperties::getTime).orElse(null),
                git.map(GitProperties::getShortCommitId).orElse(null),
                git.map(GitProperties::getBranch).orElse(null));
    }
}
