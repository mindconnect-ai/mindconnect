package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurns;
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
class ChatConversationConfiguration {

    @Bean
    ChatConversationLoader conversationLoader(SessionManagement sessionManagement, PluginRegistry registry,
                                            ObjectMapper objectMapper, RunningTurnStreamRegistry runningTurnStreams,
                                            ChatStreamBusRegistry streamBuses, SessionFileService sessionFileService,
                                            ChatSetup setup) {
        return new ChatConversationLoader(sessionManagement, registry, objectMapper, runningTurnStreams, streamBuses,
                sessionFileService, setup);
    }

    @Bean
    ChatShellPage chatShellPage(SessionManagement sessionManagement, PluginRegistry registry,
                                ChatConversationLoader conversationLoader, ChatStreamBusRegistry streamBuses,
                                SessionTurns sessionTurns, ChatSetup setup) {
        return new ChatShellPage(sessionManagement, registry.get(AgentManagement.class), conversationLoader,
                streamBuses, sessionTurns, setup);
    }

    @Bean
    ChatSessionLifecycle chatSessionLifecycle(SessionManagement sessionManagement, DefaultChat defaultChat) {
        return new ChatSessionLifecycle(sessionManagement, defaultChat);
    }

    @Bean
    ChatStreamPublisher chatStreamPublisher(PluginRegistry registry, SessionManagement sessionManagement,
                                            RunningTurnStreamRegistry runningTurnStreams,
                                            ChatStreamBusRegistry streamBuses, SessionTurns sessionTurns,
                                            ChatConversationLoader conversationLoader, ObjectMapper objectMapper) {
        var streamPublisher = new ChatStreamPublisher(registry, sessionManagement, runningTurnStreams, streamBuses,
                sessionTurns, conversationLoader, objectMapper);
        streamPublisher.watchSessions();
        return streamPublisher;
    }

    @Bean
    ChatTurnControl chatTurnControl(SessionManagement sessionManagement, SessionTurns sessionTurns,
                                    ChatStreamBusRegistry streamBuses,
                                    ChatConversationLoader conversationLoader, ChatStreamPublisher streamPublisher) {
        return new ChatTurnControl(sessionManagement, sessionTurns, streamBuses, conversationLoader,
                streamPublisher);
    }
}
