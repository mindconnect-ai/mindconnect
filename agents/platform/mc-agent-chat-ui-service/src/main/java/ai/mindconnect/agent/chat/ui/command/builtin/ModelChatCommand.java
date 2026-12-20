package ai.mindconnect.agent.chat.ui.command.builtin;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.ui.endpoint.UiResponse;

/** Chat UI: {@code /model} opens the chat's settings dialog, where its agent and model are picked. */
public final class ModelChatCommand implements ChatCommand {

    private final ChatAgentCopyEditor agentCopyEditor;

    public ModelChatCommand(ChatAgentCopyEditor agentCopyEditor) {
        this.agentCopyEditor = agentCopyEditor;
    }

    @Override
    public String name() {
        return "/model";
    }

    @Override
    public String description() {
        return "Pick the agent and model of this chat";
    }

    @Override
    public UiResponse run(ChatCommandRequest request) {
        return UiResponse.patch(agentCopyEditor.settingsDialog(request.chat().getManagedSession()));
    }
}
