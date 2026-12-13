package ai.mindconnect.agent.chat.ui.tool;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Optional;

/**
 * Chat UI and admin tool pickers: tries out the caller's accounts behind the named tool groups once a picker is open
 * and answers them as connection chips.
 */
@UiEndpoint(name = "ToolConnection", value = ConnectionChipComponent.CHECK_URL,
        routes = "ai.mindconnect.agent.chat.ui.route")
public class ToolConnectionUiService {

    private final ConnectionChipComponent connectionChipComponent;

    public ToolConnectionUiService(ToolRegistry toolRegistry, Optional<ChatConnectionSource> connections) {
        this.connectionChipComponent = new ConnectionChipComponent(toolRegistry,
                connections.orElse(ChatConnectionSource.NONE));
    }

    @UiGet
    public UiPatch check(UiRequest request, @UiValue UserId user) {
        return connectionChipComponent.checked(user, request.queries("group"));
    }
}
