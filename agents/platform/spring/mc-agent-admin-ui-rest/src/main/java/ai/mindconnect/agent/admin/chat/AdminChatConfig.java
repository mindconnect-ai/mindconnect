package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.api.service.connection.ToolConnectionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admin UI and embedded chat: tells the chat what the admin adds to it, the tool connections and
 * the links into the admin screens.
 */
@Configuration(proxyBeanMethods = false)
public class AdminChatConfig {

    @Bean
    AdminChatConnectionSource adminChatConnectionSource(ToolConnectionService toolConnectionService) {
        return new AdminChatConnectionSource(toolConnectionService);
    }

    @Bean
    AdminChatHost adminChatHost() {
        return new AdminChatHost();
    }
}
