package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiResponse;

/** Admin UI namespaces: forgets the session's chosen namespace once a switch has navigated away. */
public final class NamespaceSwitchReset {

    private NamespaceSwitchReset() {
    }

    /** Whether the endpoints of {@code type} switch the namespace a session works in. */
    public static boolean changesNamespace(Class<?> type) {
        return type == NamespaceUiService.class || type == ProfileNamespaceUiService.class;
    }

    /** @param sessionKey the key the host keeps the session's chosen namespace under */
    public static UiFilter forgettingSessionNamespace(String sessionKey) {
        return (request, next) -> {
            UiResponse response = next.handle(request);
            if (response instanceof UiResponse.Navigate) {
                request.session().remove(sessionKey);
            }
            return response;
        };
    }
}
