package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.rest.voice.BrowserVoiceEndpoint;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.util.Optional;

/**
 * Chat UI: brings the chat up wherever this jar is on the classpath, assembled once from the context's runtime;
 * the one bean of its screens.
 */
@AutoConfiguration
@ConditionalOnWebApplication
@Import(ChatUiEndpointConfig.class)
public class ChatUiAutoConfiguration {

    @Bean
    ChatUi chatUi(LocalManagementRuntime runtime, PluginRegistry registry, ObjectProvider<ChatHost> chatHost,
                  ObjectProvider<ChatConnectionSource> connections, ObjectProvider<BrowserVoiceEndpoint> voice) {
        return new ChatUi(new ChatUiInput(runtime, ReadCheckedLlmConfigService.of(registry),
                () -> PluginTool.offeredNames(registry), registry.get(EnvVarResolver.class), chatHost.getIfAvailable(),
                connections.getIfAvailable(),
                Optional.ofNullable(voice.getIfAvailable()).map(BrowserVoiceEndpoint::path).orElse(null)));
    }
}
