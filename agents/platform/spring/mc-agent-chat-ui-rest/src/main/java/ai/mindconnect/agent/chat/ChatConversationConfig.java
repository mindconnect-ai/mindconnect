package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.turn.ChatStreamPublisher;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.chat.ui.session.ChatShellPage;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.chat.ui.session.DefaultChat;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Chat UI: builds the parts that show a chat's conversation and run, draw and stop its turns. */
@Configuration(proxyBeanMethods = false)
class ChatConversationConfig {

    @Bean
    ChatConversationLoader conversationLoader(SessionManagement sessionManagement, PluginRegistry registry,
                                            ObjectMapper objectMapper, RunningTurnStreamRegistry runningTurnStreamRegistry,
                                            ChatStreamBusRegistry streamBusRegistry, SessionFileService sessionFileService,
                                            ChatSetup setup) {
        return new ChatConversationLoader(sessionManagement, registry, objectMapper, runningTurnStreamRegistry, streamBusRegistry,
                sessionFileService, setup);
    }

    @Bean
    ChatShellPage chatShellPage(SessionManagement sessionManagement, PluginRegistry registry,
                                ChatConversationLoader conversationLoader, ChatStreamBusRegistry streamBusRegistry,
                                SessionTurnService sessionTurnService, ChatSetup setup) {
        return new ChatShellPage(sessionManagement, registry.get(AgentManagement.class), conversationLoader,
                streamBusRegistry, sessionTurnService, setup);
    }

    @Bean
    ChatSessionLifecycle chatSessionLifecycle(SessionManagement sessionManagement, DefaultChat defaultChat) {
        return new ChatSessionLifecycle(sessionManagement, defaultChat);
    }

    @Bean
    ChatStreamPublisher chatStreamPublisher(PluginRegistry registry, SessionManagement sessionManagement,
                                            RunningTurnStreamRegistry runningTurnStreamRegistry,
                                            ChatStreamBusRegistry streamBusRegistry, SessionTurnService sessionTurnService,
                                            ChatConversationLoader conversationLoader, ObjectMapper objectMapper) {
        var streamPublisher = new ChatStreamPublisher(registry, sessionManagement, runningTurnStreamRegistry, streamBusRegistry,
                sessionTurnService, conversationLoader, objectMapper);
        streamPublisher.watchSessions();
        return streamPublisher;
    }

    @Bean
    ChatTurnControl chatTurnControl(SessionManagement sessionManagement, SessionTurnService sessionTurnService,
                                    ChatStreamBusRegistry streamBusRegistry,
                                    ChatConversationLoader conversationLoader, ChatStreamPublisher streamPublisher) {
        return new ChatTurnControl(sessionManagement, sessionTurnService, streamBusRegistry, conversationLoader,
                streamPublisher);
    }
}
