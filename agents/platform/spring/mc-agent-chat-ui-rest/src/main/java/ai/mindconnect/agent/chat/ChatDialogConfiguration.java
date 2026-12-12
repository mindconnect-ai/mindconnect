package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.service.ChatDirectoryChange;
import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.ui.session.ChatAgentEdit;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.workingdir.ChatDirectoryChoice;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.tool.ChatToolChoice;
import ai.mindconnect.agent.chat.ui.session.DefaultChat;
import ai.mindconnect.agent.chat.ui.tool.SubAgentTest;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Chat UI: builds the parts behind the chat's dialogs — default chat, agent settings, tools, sub-agents, folders. */
@Configuration(proxyBeanMethods = false)
class ChatDialogConfiguration {

    @Bean
    DefaultChat defaultChat(PluginRegistry registry, SessionManagement sessionManagement, ChatOpening chatOpener,
                            ChatSetup setup) {
        return new DefaultChat(registry.get(AgentManagement.class), sessionManagement, chatOpener, registry, setup);
    }

    @Bean
    ChatAgentEdit chatAgentEdit(SessionManagement sessionManagement, PluginRegistry registry, ChatSetup setup,
                                DefaultChat defaultChat) {
        return new ChatAgentEdit(sessionManagement, registry.get(AgentManagement.class), setup, defaultChat);
    }

    @Bean
    SubAgentTest subAgentTest(SessionManagement sessionManagement, SessionTurns sessionTurns, PluginRegistry registry) {
        return new SubAgentTest(sessionManagement, sessionTurns, registry);
    }

    @Bean
    ChatToolChoice chatToolChoice(ChatAgentEdit agentEdit, ChatComposer composer, ChatSetup setup,
                                  PluginRegistry registry, SubAgentTest subAgentTest) {
        return new ChatToolChoice(agentEdit, composer, setup, registry.get(AgentManagement.class), subAgentTest);
    }

    @Bean
    ChatDirectoryChoice chatDirectoryChoice(ObjectProvider<WorkingDirBrowser> dirBrowser, ChatSetup setup,
                                            ChatDirectoryChange chatDirectoryChange, PluginRegistry registry,
                                            ChatComposer composer) {
        return new ChatDirectoryChoice(dirBrowser.getIfAvailable(() -> new WorkingDirBrowser(setup.workingDirPolicy())),
                chatDirectoryChange,
                registry.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted), composer);
    }
}
