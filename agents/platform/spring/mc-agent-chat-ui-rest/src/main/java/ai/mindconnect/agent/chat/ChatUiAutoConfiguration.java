package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.RequestCaller;
import ai.mindconnect.agent.api.rest.controller.UploadLimitAdvice;
import ai.mindconnect.agent.api.rest.voice.BrowserVoiceEndpoint;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.chat.ui.session.SessionEventLiveParticipant;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.MenuContribution;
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
 * Chat UI: brings the chat up wherever this jar is on the classpath, assembled once from the context's runtime, mounts
 * it on the router through {@link ChatUi#mountOn} — inside the endpoint filter beans that pick a chat class, with the
 * toast for an upload above Spring's multipart limits — and gives its @UiEndpoint services the caller of a request
 * (the admin UI's screens on the same router too).
 */
@AutoConfiguration
@ConditionalOnWebApplication
public class ChatUiAutoConfiguration {

    @Bean
    public UiRequestCustomizer callerOfTheRequest(ScopeSupplier scope) {
        return (http, request) -> request.value(UserId.class, () -> RequestCaller.requireCaller(scope));
    }

    @Bean
    UiRouterCustomizer chatEndpoints(ChatUi chatUi, ObjectProvider<UiEndpointFilter> endpointFilters,
                                     MultipartProperties multipart) {
        return router -> chatUi.mountOn(router, UiEndpointFilterSelection.filtersAround(endpointFilters),
                UploadLimitAdvice.message(multipart));
    }

    @Bean
    MenuContribution chatMenuContribution(ChatUi chatUi) {
        return chatUi.chatSessionUiService().menuContribution();
    }

    @Bean
    LiveParticipant chatLiveParticipant(LocalManagementRuntime runtime) {
        return SessionEventLiveParticipant.of(runtime);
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
