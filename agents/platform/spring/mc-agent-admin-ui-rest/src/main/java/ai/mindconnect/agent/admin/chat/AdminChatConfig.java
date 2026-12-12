package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.admin.setup.ToolConnections;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Tells the embedded chat what the admin UI adds to it: the tool connections and the links into its screens. */
@Configuration(proxyBeanMethods = false)
public class AdminChatConfig {

    @Bean
    AdminChatConnections adminChatConnections(ToolConnections toolConnections) {
        return new AdminChatConnections(toolConnections);
    }

    @Bean
    AdminChatHostLinks adminChatHostLinks() {
        return new AdminChatHostLinks();
    }
}
