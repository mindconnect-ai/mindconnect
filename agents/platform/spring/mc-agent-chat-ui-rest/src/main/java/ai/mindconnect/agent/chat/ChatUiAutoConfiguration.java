package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.rest.voice.BrowserVoiceEndpoint;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.context.annotation.Bean;

import java.util.Optional;

/**
 * Chat UI: brings the chat up wherever this jar is on the classpath, assembled once from the context's runtime, binds
 * its @UiEndpoint services to the router and gives them the caller of a request (the admin UI's screens on the same
 * router too), the toast for a change the chat refused and the toast for an upload above the limits.
 */
@AutoConfiguration
@ConditionalOnWebApplication
public class ChatUiAutoConfiguration {

    @Bean
    public UiRequestCustomizer callerOfTheRequest(ScopeSupplier scope) {
        return (http, request) -> request.value(UserId.class, () -> CurrentUserWebConfig.requireCaller(scope));
    }

    @Bean
    UiEndpointFilter chatRefusalAsToast() {
        return ChatScreens.chatRefusalAsToast();
    }

    @Bean
    UiRouterCustomizer chatEndpoints(ChatUi chatUi, ObjectProvider<UiEndpointFilter> endpointFilters,
                                     MultipartProperties multipart) {
        return ChatScreens.endpointsWithUploadTooLargeAsToast(chatUi, endpointFilters, multipart);
    }

    @Bean
    ChatUi chatUi(LocalManagementRuntime runtime, PluginRegistry registry, ObjectProvider<ChatHost> chatHost,
                  ObjectProvider<ChatConnectionSource> connections, ObjectProvider<BrowserVoiceEndpoint> voice) {
        return new ChatUi(new ChatUiInput(runtime, ReadCheckedLlmConfigService.of(registry),
                () -> PluginTool.offeredNames(registry), registry.get(EnvVarResolver.class), chatHost.getIfAvailable(),
                connections.getIfAvailable(),
                Optional.ofNullable(voice.getIfAvailable()).map(BrowserVoiceEndpoint::path).orElse(null)));
    }
}
