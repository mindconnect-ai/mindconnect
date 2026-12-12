package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.api.service.connection.ToolConnectionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Tells the embedded chat what the admin UI adds to it: the tool connections and the links into its screens. */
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
