package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;

/** Chat UI tests: the chat's UI services and their parts, assembled by {@link ChatUi} as a host assembles them. */
public final class ChatUiFixture {

    public final ChatUi chatUi;
    public final ChatSessionUiService chatSession;
    public final ChatSettingsUiService chatSettings;
    public final TurnUiService turn;
    public final RunningTurnUiService runningTurn;
    public final ChatStreamBusRegistry streamBusRegistry;

    public ChatUiFixture(LocalManagementRuntime runtime, PluginRegistry registry, LlmConfigService llmConfigService) {
        this.chatUi = new ChatUi(new ChatUiInput(runtime, llmConfigService, () -> PluginTool.offeredNames(registry),
                () -> registry.all(ChatCommand.class), null, null, null, null));
        this.chatSession = chatUi.chatSessionUiService();
        this.chatSettings = chatUi.chatSettingsUiService();
        this.turn = chatUi.turnUiService();
        this.runningTurn = chatUi.runningTurnUiService();
        this.streamBusRegistry = chatUi.streamBusRegistry();
    }

    public static Object body(UiResponse response) {
        return switch (response) {
            case UiResponse.Page page -> page.page();
            case UiResponse.Patch patch -> patch.patch();
            default -> response;
        };
    }
}
