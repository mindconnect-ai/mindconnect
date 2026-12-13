package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.api.service.SessionDirectoryChange;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.ChatUiInput;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;

import static org.mockito.Mockito.mock;

/** Chat UI tests: the chat's UI services and their parts, assembled by {@link ChatUi} as a host assembles them. */
public final class ChatUiFixture {

    public final ChatUi chatUi;
    public final ChatSessionUiService chatSession;
    public final ChatSettingsUiService chatSettings;
    public final TurnUiService turn;
    public final RunningTurnUiService runningTurn;
    public final ChatTurnControl turnControl;
    public final ChatStreamBusRegistry streamBusRegistry;

    public ChatUiFixture(ManagementRuntime runtime, PluginRegistry registry, SessionStarter sessionStarter,
                         LlmConfigService llmConfigService) {
        this.chatUi = new ChatUi(new ChatUiInput(runtime, llmConfigService, new SessionTurnService(registry),
                sessionStarter, mock(SessionFileService.class), mock(SessionDirectoryChange.class),
                new SessionOwnership(registry), () -> PluginTool.offeredNames(registry), null, null, null, null));
        this.chatSession = chatUi.get(ChatSessionUiService.class);
        this.chatSettings = chatUi.get(ChatSettingsUiService.class);
        this.turn = chatUi.get(TurnUiService.class);
        this.runningTurn = chatUi.get(RunningTurnUiService.class);
        this.turnControl = chatUi.get(ChatTurnControl.class);
        this.streamBusRegistry = chatUi.get(ChatStreamBusRegistry.class);
    }

    public static Object body(UiResponse response) {
        return switch (response) {
            case UiResponse.Page page -> page.page();
            case UiResponse.Patch patch -> patch.patch();
            default -> response;
        };
    }
}
