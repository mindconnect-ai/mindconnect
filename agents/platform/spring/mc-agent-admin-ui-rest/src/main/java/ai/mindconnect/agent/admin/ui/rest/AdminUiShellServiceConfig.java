package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.chat.AdminChatConnectionSource;
import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.profile.ApiTokenUiService;
import ai.mindconnect.agent.admin.ui.profile.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.profile.UserToolUiService;
import ai.mindconnect.agent.admin.ui.shell.AboutUiService;
import ai.mindconnect.agent.admin.ui.shell.ApiExplorerUiService;
import ai.mindconnect.agent.admin.ui.shell.EntryUiService;
import ai.mindconnect.agent.admin.ui.shell.IconCatalogUiService;
import ai.mindconnect.agent.admin.ui.shell.NotificationUiService;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorUiService;
import ai.mindconnect.agent.admin.ui.shell.UserStreamUiService;
import ai.mindconnect.agent.api.service.connection.ToolConnectionService;
import ai.mindconnect.agent.api.service.connection.UserSetupService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admin UI: hands the shell and the profile of the {@link AdminUi} to Spring, with the layout, the tool
 * connections and what the admin adds to the embedded chat, which other configurations ask for.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiShellServiceConfig {

    @Bean
    AdminLayoutFactory adminLayoutFactory(AdminUi adminUi) {
        return adminUi.shellAdminUi().adminLayoutFactory();
    }

    @Bean
    AboutUiService aboutUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().aboutUiService();
    }

    @Bean
    ApiExplorerUiService apiExplorerUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().apiExplorerUiService();
    }

    @Bean
    EntryUiService entryUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().entryUiService();
    }

    @Bean
    IconCatalogUiService iconCatalogUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().iconCatalogUiService();
    }

    @Bean
    NotificationUiService notificationUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().notificationUiService();
    }

    @Bean
    TaskMonitorUiService taskMonitorUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().taskMonitorUiService();
    }

    @Bean
    UserStreamUiService userStreamUiService(AdminUi adminUi) {
        return adminUi.shellAdminUi().userStreamUiService();
    }

    @Bean
    ToolConnectionService toolConnectionService(AdminUi adminUi) {
        return adminUi.profileAdminUi().toolConnectionService();
    }

    @Bean
    UserSetupService userSetupService(AdminUi adminUi) {
        return adminUi.profileAdminUi().userSetupService();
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
    ApiTokenUiService apiTokenUiService(AdminUi adminUi) {
        return adminUi.profileAdminUi().apiTokenUiService();
    }

    @Bean
    ConnectionUiService connectionUiService(AdminUi adminUi) {
        return adminUi.profileAdminUi().connectionUiService();
    }

    @Bean
    UserToolUiService userToolUiService(AdminUi adminUi) {
        return adminUi.profileAdminUi().userToolUiService();
    }

    @Bean
    UserMemoryUiService userMemoryUiService(AdminUi adminUi) {
        return adminUi.profileAdminUi().userMemoryUiService();
    }

    @Bean
    ProfileUiService profileUiService(AdminUi adminUi) {
        return adminUi.profileAdminUi().profileUiService();
    }
}
