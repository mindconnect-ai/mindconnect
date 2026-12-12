package ai.mindconnect.agent.admin.setup;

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
    ToolConnections toolConnections(ObjectProvider<ToolRegistry> tools, ObjectProvider<ConnectionService> connections,
                                    ObjectProvider<OAuthConnections> oauth) {
        return new ToolConnections(() -> Optional.ofNullable(tools.getIfAvailable()),
                () -> Optional.ofNullable(connections.getIfAvailable()),
                () -> Optional.ofNullable(oauth.getIfAvailable()));
    }

    @Bean
    UserTools userTools(ObjectProvider<ToolRegistry> tools, ObjectProvider<UserToolService> userTools,
                        ToolConnections connections, ObjectProvider<ToolRepository> toolSettings) {
        return new UserTools(() -> Optional.ofNullable(tools.getIfAvailable()),
                () -> Optional.ofNullable(userTools.getIfAvailable()), connections,
                () -> Optional.ofNullable(toolSettings.getIfAvailable()));
    }

    @Bean
    ConnectionSetupCheck connectionSetupCheck(ToolConnections connections) {
        return new ConnectionSetupCheck(connections);
    }

    /** Every check there is, in their order. */
    @Bean
    UserSetup userSetup(ObjectProvider<SetupCheck> checks, ObjectProvider<NotificationService> notifications) {
        return new UserSetup(checks.orderedStream().toList(), () -> Optional.ofNullable(notifications.getIfAvailable()));
    }
}
