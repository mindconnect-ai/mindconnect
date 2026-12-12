package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.ui.endpoint.UiHandler;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Admin UI namespaces: forgets the session's chosen namespace once a switch has navigated away. */
@Configuration
public class NamespaceSwitchConfig {

    @Bean
    UiEndpointFilter forgetSessionNamespaceAfterSwitch() {
        return UiEndpointFilter.of(NamespaceSwitchConfig::changesNamespace, NamespaceSwitchConfig::forgetSessionNamespace);
    }

    static boolean changesNamespace(Class<?> type) {
        return type == NamespaceUiService.class || type == ProfileNamespaceUiService.class;
    }

    static UiResponse forgetSessionNamespace(UiRequest request, UiHandler next) throws Exception {
        UiResponse response = next.handle(request);
        if (response instanceof UiResponse.Navigate) {
            request.session().remove(NamespaceSelection.SESSION_KEY);
        }
        return response;
    }
}
