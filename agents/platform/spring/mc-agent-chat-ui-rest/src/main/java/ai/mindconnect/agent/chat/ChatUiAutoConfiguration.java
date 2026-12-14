package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.rest.voice.BrowserVoiceEndpoint;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.util.Optional;

/** Chat UI: brings the chat up wherever this jar is on the classpath, assembled once from the context's runtime and services. */
@AutoConfiguration
@ConditionalOnWebApplication
@Import({ChatUiEndpointConfig.class, ChatUiServiceConfig.class})
public class ChatUiAutoConfiguration {

    @Bean
    ChatUi chatUi(LocalManagementRuntime runtime, LlmConfigService llmConfigService,
                  SessionAttachmentService sessionAttachmentService, SessionChatStoreService sessionChatStoreService,
                  PluginRegistry registry,
                  ObjectProvider<EnvVarResolver> environment, ObjectProvider<ChatHost> chatHost,
                  ObjectProvider<ChatConnectionSource> connections, ObjectProvider<BrowserVoiceEndpoint> voice) {
        return new ChatUi(new ChatUiInput(runtime, llmConfigService, sessionAttachmentService, sessionChatStoreService,
                () -> PluginTool.offeredNames(registry), environment.getIfAvailable(), chatHost.getIfAvailable(),
                connections.getIfAvailable(), Optional.ofNullable(voice.getIfAvailable()).map(BrowserVoiceEndpoint::path)
                .orElse(null)));
    }
}
