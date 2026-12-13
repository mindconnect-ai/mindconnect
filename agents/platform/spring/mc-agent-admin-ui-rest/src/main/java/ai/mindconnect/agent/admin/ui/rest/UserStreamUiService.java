package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.service.UserStream;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

/** Admin UI shell: the live user stream every admin page attaches to. */
@UiEndpoint(name = "UserStream", value = UserStream.STREAM_URL, routes = "ai.mindconnect.agent.admin.ui.rest")
public class UserStreamUiService {

    private final UserStream userStream;
    private final ScopeSupplier scope;

    public UserStreamUiService(UserStream userStream, ScopeSupplier scope) {
        this.userStream = userStream;
        this.scope = scope;
    }

    @UiGet(stream = true)
    public UiResponse stream(@UiValue UserId user) {
        Namespace attachedIn = scope.namespace();
        return UiResponse.stream(UserStream.CHANNEL_ID, "Live updates", null,
                page -> userStream.attach(page, user.value(), attachedIn));
    }
}
