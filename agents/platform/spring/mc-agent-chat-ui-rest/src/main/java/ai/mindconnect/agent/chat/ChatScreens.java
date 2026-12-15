package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.rest.controller.UploadLimitAdvice;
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
import ai.mindconnect.ui.endpoint.spring.UiRouterCustomizer;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;

import java.util.Set;

/**
 * Chat UI screens on the router: the chat's @UiEndpoint services with the toast for an upload above the limits, and
 * the toast for a change the chat refused.
 */
final class ChatScreens {

    static final Set<Class<?>> REFUSALS_AS_TOAST = Set.of(ChatSessionUiService.class, ChatSettingsUiService.class,
            ChatDirectoryUiService.class, ChatToolUiService.class, SubAgentUiService.class, TurnUiService.class);

    private ChatScreens() {
    }

    static UiEndpointFilter chatRefusalAsToast() {
        return UiEndpointFilter.of(REFUSALS_AS_TOAST::contains,
                UiFilter.only(route -> !route.equals(ChatSessionRoutes.FORK_AS_CHILD), new NotAppliedToast()));
    }

    static UiRouterCustomizer endpointsWithUploadTooLargeAsToast(ChatUi chatUi,
                                                                 ObjectProvider<UiEndpointFilter> endpointFilters,
                                                                 MultipartProperties multipart) {
        UiEndpointRegistrar chatEndpointRegistrar = new UiEndpointRegistrar(chatUi.endpoints(), endpointFilters);
        return router -> {
            chatEndpointRegistrar.customize(router);
            router.onError(UiRequest.TooLargeException.class, tooLarge -> UiResponse.patch(UiPatch.of()
                    .toast(UiToast.error(UploadLimitAdvice.message(multipart)).title("Upload failed").sticky())));
        };
    }
}
