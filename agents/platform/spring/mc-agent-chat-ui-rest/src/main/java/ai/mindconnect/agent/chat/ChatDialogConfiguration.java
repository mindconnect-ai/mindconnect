package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.service.SessionDirectoryChange;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryDialog;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.tool.ChatToolDialog;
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
    DefaultChat defaultChat(PluginRegistry registry, SessionManagement sessionManagement, SessionStarter sessionStarter,
                            ChatSetup setup) {
        return new DefaultChat(registry.get(AgentManagement.class), sessionManagement, sessionStarter, registry, setup);
    }

    @Bean
    ChatAgentCopyEditor chatAgentCopyEditor(SessionManagement sessionManagement, PluginRegistry registry, ChatSetup setup,
                                DefaultChat defaultChat) {
        return new ChatAgentCopyEditor(sessionManagement, registry.get(AgentManagement.class), setup, defaultChat);
    }

    @Bean
    SubAgentTest subAgentTest(SessionManagement sessionManagement, SessionTurnService sessionTurnService, PluginRegistry registry) {
        return new SubAgentTest(sessionManagement, sessionTurnService, registry);
    }

    @Bean
    ChatToolDialog chatToolDialog(ChatAgentCopyEditor agentCopyEditor, ChatComposer composer, ChatSetup setup,
                                  PluginRegistry registry, SubAgentTest subAgentTest) {
        return new ChatToolDialog(agentCopyEditor, composer, setup, registry.get(AgentManagement.class), subAgentTest);
    }

    @Bean
    ChatDirectoryDialog chatDirectoryDialog(ObjectProvider<WorkingDirBrowser> dirBrowser, ChatSetup setup,
                                            SessionDirectoryChange sessionDirectoryChange, PluginRegistry registry,
                                            ChatComposer composer) {
        return new ChatDirectoryDialog(dirBrowser.getIfAvailable(() -> new WorkingDirBrowser(setup.workingDirPolicy())),
                sessionDirectoryChange,
                registry.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted), composer);
    }
}
