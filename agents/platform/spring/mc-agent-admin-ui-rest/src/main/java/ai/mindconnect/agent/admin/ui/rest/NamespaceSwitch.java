package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.namespace.NamespaceSwitchReset;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiHandler;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;

/** Admin UI namespaces: forgets the session's chosen namespace once a switch has navigated away. */
public final class NamespaceSwitch {

    private static final UiFilter FORGETTING =
            NamespaceSwitchReset.forgettingSessionNamespace(NamespaceSelection.SESSION_KEY);

    private NamespaceSwitch() {
    }

    static UiEndpointFilter forgetSessionNamespaceAfterSwitch() {
        return UiEndpointFilter.of(NamespaceSwitchReset::changesNamespace,
                NamespaceSwitch::forgetSessionNamespace);
    }

    static UiResponse forgetSessionNamespace(UiRequest request, UiHandler next) throws Exception {
        return FORGETTING.filter(request, next);
    }
}
