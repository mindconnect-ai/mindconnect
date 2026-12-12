package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.service.MigrationService;
import ai.mindconnect.agent.admin.service.TaskMonitor;
import ai.mindconnect.agent.admin.ui.BuildInfo;
import ai.mindconnect.agent.admin.ui.service.AboutUiService;
import ai.mindconnect.agent.admin.ui.service.ApiExplorerUiService;
import ai.mindconnect.agent.admin.ui.service.MigrationUiService;
import ai.mindconnect.agent.admin.ui.service.NotificationUiService;
import ai.mindconnect.agent.admin.ui.service.TaskMonitorUiService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.user.port.in.NotificationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Makes the UI services of the shell around the screens — the About dialog, the task queue, the notifications —
 * and of the installation's own screens, the API explorer and the migrations; optional beans are looked up at each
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
}
