package ai.mindconnect.agent.admin.setup;

import ai.mindconnect.agent.api.service.connection.ConnectionSetupCheck;
import ai.mindconnect.agent.api.service.connection.SetupCheck;
import ai.mindconnect.agent.api.service.connection.ToolConnectionService;
import ai.mindconnect.agent.api.service.connection.UserSetup;
import ai.mindconnect.agent.api.service.connection.UserToolAccount;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.port.in.UserToolService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Makes what a user has to set up: the connections the tools want, the tools of their own, and the checks
 * run when they sign in. Optional beans are looked up at each use.
 */
@Configuration(proxyBeanMethods = false)
public class SetupServiceConfig {

    @Bean
    ToolConnectionService toolConnectionService(ObjectProvider<ToolRegistry> tools, ObjectProvider<ConnectionService> connections,
                                    ObjectProvider<OAuthConnections> oauth) {
        return new ToolConnectionService(() -> Optional.ofNullable(tools.getIfAvailable()),
                () -> Optional.ofNullable(connections.getIfAvailable()),
                () -> Optional.ofNullable(oauth.getIfAvailable()));
    }

    @Bean
    UserToolAccount userToolAccount(ObjectProvider<ToolRegistry> tools, ObjectProvider<UserToolService> userTools,
                        ToolConnectionService toolConnectionService, ObjectProvider<ToolRepository> toolSettings) {
        return new UserToolAccount(() -> Optional.ofNullable(tools.getIfAvailable()),
                () -> Optional.ofNullable(userTools.getIfAvailable()), toolConnectionService,
                () -> Optional.ofNullable(toolSettings.getIfAvailable()));
    }

    @Bean
    ConnectionSetupCheck connectionSetupCheck(ToolConnectionService toolConnectionService) {
        return new ConnectionSetupCheck(toolConnectionService);
    }

    @Bean
    UserSetup userSetup(ObjectProvider<SetupCheck> checks, ObjectProvider<NotificationService> notifications) {
        return new UserSetup(checks.orderedStream().toList(), () -> Optional.ofNullable(notifications.getIfAvailable()));
    }
}
