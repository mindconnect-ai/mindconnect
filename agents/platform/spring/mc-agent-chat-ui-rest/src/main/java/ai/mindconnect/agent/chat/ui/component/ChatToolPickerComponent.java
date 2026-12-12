package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.route.ChatToolRoutes;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.model.UiNode;

import java.util.Map;
import java.util.Set;


/** Chat UI: the tool picker of a chat, each switch and group switch posting to the chat's own tools. */
public final class ChatToolPickerComponent {

    private ChatToolPickerComponent() {
    }

    public static UiNode node(SessionId sessionId, Map<String, Set<String>> byGroup, Map<String, ToolState> states,
                              Map<String, String> subgroups, ConnectionChipComponent.ForPicker chip) {
        String session = sessionId.value();
        return ToolPickerComponent.node(byGroup, states, subgroups,
                (tool, state) -> ChatToolRoutes.setTool(session, tool, state),
                (group, state) -> ChatToolRoutes.setToolGroup(session, group, state),
                chip);
    }
}
