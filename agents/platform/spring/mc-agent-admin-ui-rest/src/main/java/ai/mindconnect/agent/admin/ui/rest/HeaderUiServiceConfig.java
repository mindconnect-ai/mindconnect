package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.management.initialdata.MigrationService;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeder;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.admin.service.TaskMonitor;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.agent.admin.ui.extension.ExtensionListPage;
import ai.mindconnect.agent.admin.ui.shell.AboutUiService;
import ai.mindconnect.agent.admin.ui.shell.ApiExplorerUiService;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.migration.MigrationUiService;
import ai.mindconnect.agent.admin.ui.shell.NotificationUiService;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorUiService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.user.port.in.NotificationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Makes the UI services of the shell around the screens — the About dialog, the task queue, the notifications —
 * and of the installation's own screens, the API explorer, the migrations and the extensions; optional beans are looked up at each
 * use.
 */
@Configuration
public class HeaderUiServiceConfig {

    @Bean
    AboutUiService aboutUiService(BuildInfo info) {
        return new AboutUiService(info);
    }

    @Bean
    ApiExplorerUiService apiExplorerUiService() {
        return new ApiExplorerUiService();
    }

    @Bean
    TaskMonitorUiService taskMonitorUiService(TaskMonitor monitor, ScopeSupplier scope) {
        return new TaskMonitorUiService(monitor, scope);
    }

    @Bean
    NotificationUiService notificationUiService(ObjectProvider<NotificationService> notifications) {
        return new NotificationUiService(() -> Optional.ofNullable(notifications.getIfAvailable()));
    }

    @Bean
    MigrationUiService migrationUiService(MigrationService migrationService) {
        return new MigrationUiService(migrationService);
    }

    @Bean
    ExtensionUiService extensionUiService(ExtensionService extensionService, ObjectProvider<ExtensionAudit> audit,
                                          ObjectProvider<ContributionChecker> checker,
                                          ObjectProvider<NamespaceSeeding> seeding) {
        return new ExtensionUiService(extensionService,
                manifests -> new ExtensionListPage.Classpath(audit.getIfAvailable(ExtensionAudit::clean).unmanaged(),
                        Optional.ofNullable(checker.getIfAvailable()).map(check -> check.checkAll(manifests))
                                .orElse(Map.of())),
                () -> Optional.ofNullable(seeding.getIfAvailable()).flatMap(NamespaceSeeding::extensionsChanged)
                        .map(NamespaceSeeder.Report::installed).orElse(List.of()));
    }
}
