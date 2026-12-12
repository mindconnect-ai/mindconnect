package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

/**
 * Brings the chat surface up wherever this jar is on the classpath, so a host
 * that embeds the chat needs nothing but the dependency.
 */
@AutoConfiguration
@ConditionalOnWebApplication
@ComponentScan(basePackages = {
        "ai.mindconnect.agent.chat.ui.rest",
        "ai.mindconnect.agent.chat.service"
})
public class ChatUiAutoConfiguration {

    @Bean
    SessionOwnership sessionOwnership(PluginRegistry registry) {
        return new SessionOwnership(registry);
    }
}
