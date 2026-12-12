package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.setup.ToolConnections;
import ai.mindconnect.agent.admin.setup.UserTools;
import ai.mindconnect.agent.admin.ui.service.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.service.UserToolUiService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes the UI services of what the signed-in user keeps in their own account: connections and tools. */
@Configuration
public class AccountUiServiceConfig {

    @Bean
    ConnectionUiService connectionUiService(ToolConnections connections) {
        return new ConnectionUiService(connections);
    }

    @Bean
    UserToolUiService userToolUiService(UserTools userTools) {
        return new UserToolUiService(userTools);
    }
}
