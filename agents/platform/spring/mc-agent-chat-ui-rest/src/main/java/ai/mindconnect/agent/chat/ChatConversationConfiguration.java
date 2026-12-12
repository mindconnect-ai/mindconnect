package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.ui.stream.ActiveStreams;
import ai.mindconnect.agent.chat.ui.stream.SessionStreams;
import ai.mindconnect.agent.chat.ui.turn.ChatDrawer;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.session.ChatShellPage;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.ConversationFactory;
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
    ConversationFactory conversationFactory(SessionManagement sessionManagement, PluginRegistry registry,
                                            ObjectMapper objectMapper, ActiveStreams activeStreams,
                                            SessionStreams sessionStreams, SessionFileService sessionFileService,
                                            ChatSetup setup) {
        return new ConversationFactory(sessionManagement, registry, objectMapper, activeStreams, sessionStreams,
                sessionFileService, setup);
    }

    @Bean
    ChatShellPage chatShellPage(SessionManagement sessionManagement, PluginRegistry registry,
                                ConversationFactory conversationFactory, SessionStreams sessionStreams,
                                SessionTurns sessionTurns, ChatSetup setup, DefaultChat defaultChat) {
        return new ChatShellPage(sessionManagement, registry.get(AgentManagement.class), conversationFactory,
                sessionStreams, sessionTurns, setup, defaultChat);
    }

    @Bean
    ChatDrawer chatDrawer(PluginRegistry registry, SessionManagement sessionManagement, ActiveStreams activeStreams,
                          SessionStreams sessionStreams, SessionTurns sessionTurns,
                          ConversationFactory conversationFactory, ObjectMapper objectMapper) {
        var drawer = new ChatDrawer(registry, sessionManagement, activeStreams, sessionStreams, sessionTurns,
                conversationFactory, objectMapper);
        drawer.watchSessions();
        return drawer;
    }

    @Bean
    ChatTurnControl chatTurnControl(SessionManagement sessionManagement, SessionTurns sessionTurns,
                                    PluginRegistry registry, SessionStreams sessionStreams,
                                    ConversationFactory conversationFactory, ChatDrawer drawer) {
        return new ChatTurnControl(sessionManagement, sessionTurns, registry, sessionStreams, conversationFactory,
                drawer);
    }
}
