package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.setup.ToolConnections;
import ai.mindconnect.agent.admin.setup.UserTools;
import ai.mindconnect.agent.admin.ui.service.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.service.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.service.UserToolUiService;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Makes the UI services of what the signed-in user keeps in their own account: connections and tools, and of what
 * agents remember about them.
 */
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

    /** The memory and the agents are found once, in the runtime's registry if there is one. */
    @Bean
    UserMemoryUiService userMemoryUiService(ObjectProvider<PluginRegistry> registry) {
        Optional<PluginRegistry> found = registry.stream().findFirst();
        Optional<UserMemoryService> memory = found.flatMap(plugins -> plugins.find(UserMemoryService.class));
        Optional<AgentManagement> agentManagement = found.flatMap(plugins -> plugins.find(AgentManagement.class));
        return new UserMemoryUiService(() -> memory, () -> agentManagement);
    }
}
