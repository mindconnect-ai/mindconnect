package ai.mindconnect.agent.admin.ui.rest;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ai.mindconnect.agent.admin.ui.rest.web.ServletChatNavigation;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.ChatHistorySource;

/**
 * Admin UI: the chats the side navigation lists, read from the chat module's source. Asked for on each request, not
 * when the admin UI is built: the chat is assembled after it.
 */
@Configuration(proxyBeanMethods = false)
public class ChatNavigationConfig {

    @Bean
    ChatNavigation chatNavigation(ObjectProvider<ChatHistorySource> chatHistorySource, ScopeSupplier scope) {
        return new ServletChatNavigation(() -> Optional.ofNullable(chatHistorySource.getIfAvailable()), scope);
    }
}
