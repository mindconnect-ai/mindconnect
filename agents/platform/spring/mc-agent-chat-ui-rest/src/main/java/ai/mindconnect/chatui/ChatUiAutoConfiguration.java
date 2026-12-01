package ai.mindconnect.chatui;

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
        "ai.mindconnect.chatui.ui.controller",
        "ai.mindconnect.chatui.service"
})
public class ChatUiAutoConfiguration {
}
