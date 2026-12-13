package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.ChatToolCatalog;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.ServiceLoader;

/**
 * Chat UI of one host: builds the chat's parts and UI services once by hand from what the host hands in and the
 * runtime provides, starts drawing the chats pages listen to, hands out the UI services and stops the streams when closed.
 */
public final class ChatUi implements AutoCloseable {

    private static final String CHAT_UI = ChatUi.class.getPackageName();

    private final ChatTurnAssembly turn;
    private final ChatUiServiceSet uiServiceSet;

    public ChatUi(ChatUiInput input) {
        ChatRuntime chatRuntime = ChatRuntime.of(input.runtime());
        ChatSetup setup = setup(input);
        this.turn = ChatTurnAssembly.of(input, chatRuntime, input.runtime().get(ObjectMapper.class), setup);
        ChatDialogAssembly dialog = ChatDialogAssembly.of(input, chatRuntime, setup, turn);
        this.uiServiceSet = ChatUiServiceSet.of(input, chatRuntime, turn, dialog);
        turn.streamPublisher().watchSessions();
    }

    private static ChatSetup setup(ChatUiInput input) {
        ManagementRuntime runtime = input.runtime();
        ToolRegistry toolRegistry = runtime.get(ToolRegistry.class);
        return new ChatSetup(input.llmConfigService(), input.environment(), input.voicePath(),
                runtime.find(WorkingDirPolicy.class).orElseGet(WorkingDirPolicy::unrestricted), input.chatHost(),
                new ConnectionChipComponent(toolRegistry, input.chatConnectionSource()),
                new ChatToolCatalog(toolRegistry, input.offeredPluginTools()));
    }

    public static List<Class<?>> uiServiceTypes() {
        return ServiceLoader.load(UiEndpointBinding.class, ChatUi.class.getClassLoader()).stream()
                .<Class<?>>map(binding -> binding.get().type())
                .filter(type -> type.getPackageName().startsWith(CHAT_UI + "."))
                .toList();
    }

    public List<Object> uiServices() {
        return uiServiceSet.all();
    }

    public ChatSessionUiService chatSessionUiService() {
        return uiServiceSet.chatSessionUiService();
    }

    public ChatSettingsUiService chatSettingsUiService() {
        return uiServiceSet.chatSettingsUiService();
    }

    public TurnUiService turnUiService() {
        return uiServiceSet.turnUiService();
    }

    public RunningTurnUiService runningTurnUiService() {
        return uiServiceSet.runningTurnUiService();
    }

    public ChatTurnControl turnControl() {
        return turn.turnControl();
    }

    public ChatStreamBusRegistry streamBusRegistry() {
        return turn.streamBusRegistry();
    }

    public RunningTurnStreamRegistry runningTurnStreamRegistry() {
        return turn.runningTurnStreamRegistry();
    }

    @Override
    public void close() {
        turn.streamBusRegistry().close();
    }
}
