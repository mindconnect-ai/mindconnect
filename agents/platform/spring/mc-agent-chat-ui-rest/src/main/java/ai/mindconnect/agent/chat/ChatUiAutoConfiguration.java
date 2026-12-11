package ai.mindconnect.agent.chat;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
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
}
