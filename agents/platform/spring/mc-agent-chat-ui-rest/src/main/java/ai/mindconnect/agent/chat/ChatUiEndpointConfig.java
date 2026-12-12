package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUserWebConfig;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import ai.mindconnect.agent.chat.ui.common.NotAppliedToast;
import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.tool.ChatToolUiService;
import ai.mindconnect.agent.chat.ui.tool.SubAgentUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.chat.ui.workingdir.WorkingDirUiService;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.Set;

/**
 * Chat UI: the Spring side of the chat's @UiEndpoint services, the caller of a request and the toast for a change
 * the chat refused.
 */
@Configuration(proxyBeanMethods = false)
@Import(ChatUiServiceRegistrar.class)
public class ChatUiEndpointConfig {

    static final Set<Class<?>> REFUSALS_AS_TOAST = Set.of(ChatSessionUiService.class, ChatSettingsUiService.class,
            WorkingDirUiService.class, ChatToolUiService.class, SubAgentUiService.class, TurnUiService.class);

    @Bean
    UiRequestCustomizer chatCallerOfTheRequest(CurrentUsers currentUsers) {
        return (http, request) -> request.value(UserId.class, () -> CurrentUserWebConfig.requireCaller(currentUsers));
    }

    @Bean
    UiEndpointFilter chatRefusalAsToast() {
        return UiEndpointFilter.of(REFUSALS_AS_TOAST::contains,
                UiFilter.only(route -> !route.equals(ChatSessionRoutes.BRANCH_OFF), new NotAppliedToast()));
    }
}
