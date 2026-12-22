package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;

/** Admin UI shell: the live user stream every admin page attaches to. */
@UiEndpoint(name = "UserStream", value = UserStream.STREAM_URL, routes = "ai.mindconnect.agent.admin.ui.route")
public class UserStreamUiService {

    private final UserStream userStream;
    private final LocalManagementRuntime runtime;

    public UserStreamUiService(UserStream userStream, LocalManagementRuntime runtime) {
        this.userStream = userStream;
        this.runtime = runtime;
    }

    @UiGet(stream = true)
    public UiResponse stream(@UiValue UserId user) {
        LiveRequest request = new LiveRequest(user, runtime.scope());
        return UiResponse.stream(UserStream.CHANNEL_ID, "Live updates", null,
                page -> runtime.scopeSupplier().runIn(request.scope(), () -> userStream.attach(page, request)));
    }
}
