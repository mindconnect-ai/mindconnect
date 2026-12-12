package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.rest.voice.BrowserVoiceEndpoint;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.chat.ui.rest.ChatComposer;
import ai.mindconnect.agent.chat.ui.rest.ChatSetup;
import ai.mindconnect.agent.chat.ui.rest.ToolOffer;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

/** Chat UI: brings the chat up wherever this jar is on the classpath, with its setup, composer and ownership check. */
@AutoConfiguration
@ConditionalOnWebApplication
@Import({ChatDialogConfiguration.class, ChatConversationConfiguration.class})
@ComponentScan(basePackages = "ai.mindconnect.agent.chat.ui.rest")
public class ChatUiAutoConfiguration {

    @Bean
    SessionStreams sessionStreams() {
        return new SessionStreams();
    }

    @Bean
    ActiveStreams activeStreams() {
        return new ActiveStreams();
    }

    @Bean
    SessionOwnership sessionOwnership(PluginRegistry registry) {
        return new SessionOwnership(registry);
    }

    @Bean
    ChatSetup chatSetup(LlmConfigService llmConfigService, ObjectProvider<EnvVarResolver> environment,
                        ObjectProvider<BrowserVoiceEndpoint> voice, WorkingDirPolicy workingDirPolicy,
                        ObjectProvider<ChatHost> chatHost, ObjectProvider<ChatConnectionSource> connections,
                        ToolRegistry toolRegistry, PluginRegistry registry) {
        BrowserVoiceEndpoint endpoint = voice.getIfAvailable();
        return new ChatSetup(llmConfigService, environment.getIfAvailable(EnvVarResolver::system),
                endpoint == null ? null : endpoint.path(), workingDirPolicy,
                chatHost.getIfAvailable(() -> ChatHost.NONE),
                new ConnectionChipComponent(toolRegistry, connections.getIfAvailable(() -> ChatConnectionSource.NONE)),
                new ToolOffer(toolRegistry, registry));
    }

    @Bean
    ChatComposer chatComposer(SessionManagement sessionManagement, PluginRegistry registry,
                              SessionFileService sessionFileService, ActiveStreams activeStreams, ChatSetup setup) {
        return new ChatComposer(sessionManagement, registry.get(AgentManagement.class), sessionFileService,
                activeStreams, setup);
    }
}
