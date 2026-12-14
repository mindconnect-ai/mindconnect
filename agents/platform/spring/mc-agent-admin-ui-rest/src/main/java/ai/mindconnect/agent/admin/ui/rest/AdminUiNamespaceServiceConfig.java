package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.initialdata.InitialDataUpdateUiService;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceGroupUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.admin.ui.namespace.NoAccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiResponse;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admin UI: hands the namespaces and the installation of the {@link AdminUi} to Spring, seeds once every bean
 * is there, takes a new user in and answers a browser that loads a screen with the branded SPA shell.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiNamespaceServiceConfig {

    @Bean
    AccessUiService accessUiService(AdminUi adminUi) {
        return adminUi.namespaceAdminUi().accessUiService();
    }

    @Bean
    NamespaceGroupUiService namespaceGroupUiService(AdminUi adminUi) {
        return adminUi.namespaceAdminUi().namespaceGroupUiService();
    }

    @Bean
    NamespaceUiService namespaceUiService(AdminUi adminUi) {
        return adminUi.namespaceAdminUi().namespaceUiService();
    }

    @Bean
    NoAccessUiService noAccessUiService(AdminUi adminUi) {
        return adminUi.namespaceAdminUi().noAccessUiService();
    }

    @Bean
    ProfileNamespaceUiService profileNamespaceUiService(AdminUi adminUi) {
        return adminUi.namespaceAdminUi().profileNamespaceUiService();
    }

    @Bean
    NamespaceOnboarding namespaceOnboarding(AdminUi adminUi) {
        return adminUi.namespaceOnboarding();
    }

    @Bean
    NamespaceSeeding namespaceSeeding(AdminUi adminUi) {
        return adminUi.installationAdminUi().namespaceSeeding();
    }

    @Bean
    SmartInitializingSingleton namespaceSeedingOnFirstUse(NamespaceSeeding namespaceSeeding) {
        return namespaceSeeding::seedOnFirstUse;
    }

    @Bean
    InitialDataUpdateService initialDataUpdateService(AdminUi adminUi) {
        return adminUi.installationAdminUi().initialDataUpdateService();
    }

    @Bean
    InitialDataUpdateUiService initialDataUpdateUiService(AdminUi adminUi) {
        return adminUi.installationAdminUi().initialDataUpdateUiService();
    }

    @Bean
    ExtensionUiService extensionUiService(AdminUi adminUi) {
        return adminUi.installationAdminUi().extensionUiService();
    }

    @Bean
    UiAppShell spaShell(AdminUi adminUi) {
        BrandedDocuments brandedDocuments = adminUi.brandedDocuments();
        return (request, page) -> UiResponse.html(brandedDocuments.index(request.host()));
    }
}
