package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.rest.controller.UploadLimitAdvice;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.common.NotAppliedToast;
import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.tool.ChatToolUiService;
import ai.mindconnect.agent.chat.ui.tool.SubAgentUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryUiService;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

/**
 * Chat UI: binds the chat's @UiEndpoint services to the router and gives them the caller of a request (the admin
 * UI's screens on the same router too), the toast for a change the chat refused and the toast for an upload above
 * the limits.
 */
@Configuration(proxyBeanMethods = false)
public class ChatUiEndpointConfig {

    static final Set<Class<?>> REFUSALS_AS_TOAST = Set.of(ChatSessionUiService.class, ChatSettingsUiService.class,
            ChatDirectoryUiService.class, ChatToolUiService.class, SubAgentUiService.class, TurnUiService.class);

    @Bean
    public UiRequestCustomizer callerOfTheRequest(ScopeSupplier scope) {
        return (http, request) -> request.value(UserId.class, () -> CurrentUserWebConfig.requireCaller(scope));
    }

    @Bean
    UiEndpointFilter chatRefusalAsToast() {
        return UiEndpointFilter.of(REFUSALS_AS_TOAST::contains,
                UiFilter.only(route -> !route.equals(ChatSessionRoutes.FORK_AS_CHILD), new NotAppliedToast()));
    }

    @Bean
    UiRouterCustomizer chatEndpoints(ChatUi chatUi, ObjectProvider<UiEndpointFilter> endpointFilters) {
        return new UiEndpointRegistrar(chatUi.endpoints(), endpointFilters);
    }

    @Bean
    UiRouterCustomizer uploadTooLargeAsToast(MultipartProperties multipart) {
        return router -> router.onError(UiRequest.TooLargeException.class, tooLarge -> UiResponse.patch(UiPatch.of()
                .toast(UiToast.error(UploadLimitAdvice.message(multipart)).title("Upload failed").sticky())));
    }
}
