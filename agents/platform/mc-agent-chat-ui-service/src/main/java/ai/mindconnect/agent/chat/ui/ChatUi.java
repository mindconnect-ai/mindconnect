package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.ChatToolCatalog;
import ai.mindconnect.agent.chat.ui.dictation.DictationUiService;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryDialog;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryUiService;
import ai.mindconnect.agent.chat.ui.file.ChatFileAccess;
import ai.mindconnect.agent.chat.ui.file.ChatFileUiService;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.session.ChatShellPage;
import ai.mindconnect.agent.chat.ui.session.DefaultChat;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.tool.ChatToolDialog;
import ai.mindconnect.agent.chat.ui.tool.ChatToolUiService;
import ai.mindconnect.agent.chat.ui.tool.SubAgentTest;
import ai.mindconnect.agent.chat.ui.tool.SubAgentUiService;
import ai.mindconnect.agent.chat.ui.tool.ToolConnectionUiService;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.chat.ui.turn.ChatStreamPublisher;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.Facade;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Optional;

/**
 * Chat UI of one host: builds the chat's parts and its eleven UI services once, in order, from what the host hands in
 * and the runtime provides, starts drawing the chats pages listen to and stops the streams when closed.
 */
@Facade
public final class ChatUi implements AutoCloseable {

    private final ChatStreamBusRegistry streamBusRegistry;
    private final RunningTurnStreamRegistry runningTurnStreamRegistry;
    private final ChatSessionUiService chatSessionUiService;
    private final ChatSettingsUiService chatSettingsUiService;
    private final TurnUiService turnUiService;
    private final RunningTurnUiService runningTurnUiService;
    private final ChatStreamUiService chatStreamUiService;
    private final ChatToolUiService chatToolUiService;
    private final SubAgentUiService subAgentUiService;
    private final ToolConnectionUiService toolConnectionUiService;
    private final ChatDirectoryUiService chatDirectoryUiService;
    private final ChatFileUiService chatFileUiService;
    private final DictationUiService dictationUiService;

    public ChatUi(ChatUiInput input) {
        ManagementRuntime runtime = input.runtime();
        ChatRuntime chatRuntime = ChatRuntime.of(runtime);
        SessionManagement sessionManagement = chatRuntime.sessionManagement();
        AgentManagement agentManagement = chatRuntime.agentManagement();
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        ToolRegistry toolRegistry = runtime.get(ToolRegistry.class);
        FileStore fileStore = runtime.get(FileStore.class);
        WorkingDirPolicy workingDirPolicy = runtime.find(WorkingDirPolicy.class)
                .orElseGet(WorkingDirPolicy::unrestricted);
        WorkingDirBrowser workingDirBrowser = runtime.find(WorkingDirBrowser.class)
                .orElseGet(() -> new WorkingDirBrowser(workingDirPolicy));
        SessionDirectoryPolicy directoryPolicy = runtime.find(SessionDirectoryPolicy.class)
                .orElseGet(SessionDirectoryPolicy::unrestricted);
        Optional<AccessGuard> accessGuard = runtime.find(AccessGuard.class);
        Optional<LlmTranscriptionGateway> transcription = runtime.find(LlmTranscriptionGateway.class);
        LlmConfigService llmConfigService = input.llmConfigService();
        SessionTurnService sessionTurnService = input.sessionTurnService();
        SessionFileService sessionFileService = input.sessionFileService();
        SessionOwnership ownership = input.sessionOwnership();
        ChatConnectionSource connectionSource = input.chatConnectionSource();

        ChatSetup setup = new ChatSetup(llmConfigService, input.environment(), input.voicePath(), workingDirPolicy,
                input.chatHost(), new ConnectionChipComponent(toolRegistry, connectionSource),
                new ChatToolCatalog(toolRegistry, input.offeredPluginTools()));

        this.streamBusRegistry = new ChatStreamBusRegistry();
        this.runningTurnStreamRegistry = new RunningTurnStreamRegistry();
        ChatConversationLoader conversationLoader = new ChatConversationLoader(chatRuntime, objectMapper,
                runningTurnStreamRegistry, streamBusRegistry, sessionFileService, setup);
        ChatStreamPublisher streamPublisher = new ChatStreamPublisher(chatRuntime, runningTurnStreamRegistry,
                streamBusRegistry, sessionTurnService, conversationLoader, objectMapper);
        ChatTurnControl turnControl = new ChatTurnControl(sessionManagement, sessionTurnService, streamBusRegistry,
                conversationLoader, streamPublisher);

        DefaultChat defaultChat = new DefaultChat(agentManagement, sessionManagement, input.sessionStarter(),
                accessGuard, setup);
        ChatSessionLifecycle lifecycle = new ChatSessionLifecycle(sessionManagement, defaultChat);
        ChatAgentCopyEditor agentCopyEditor = new ChatAgentCopyEditor(sessionManagement, agentManagement, setup,
                defaultChat);
        ChatShellPage shellPage = new ChatShellPage(sessionManagement, agentManagement, conversationLoader,
                streamBusRegistry, sessionTurnService, setup);
        ChatComposer composer = new ChatComposer(sessionManagement, agentManagement, sessionFileService,
                runningTurnStreamRegistry, setup);
        SubAgentTest subAgentTest = new SubAgentTest(sessionManagement, sessionTurnService, chatRuntime.turnService());
        ChatToolDialog toolDialog = new ChatToolDialog(agentCopyEditor, composer, setup, agentManagement, subAgentTest);
        ChatDirectoryDialog directoryDialog = new ChatDirectoryDialog(workingDirBrowser, input.sessionDirectoryChange(),
                directoryPolicy, composer);
        ChatFileAccess fileAccess = new ChatFileAccess(fileStore, sessionManagement, ownership);

        this.chatSessionUiService = new ChatSessionUiService(ownership, shellPage, lifecycle, agentCopyEditor,
                sessionManagement);
        this.chatSettingsUiService = new ChatSettingsUiService(ownership, agentCopyEditor, shellPage, lifecycle);
        this.turnUiService = new TurnUiService(ownership, turnControl);
        this.runningTurnUiService = new RunningTurnUiService(sessionTurnService, streamBusRegistry, ownership,
                streamPublisher, turnControl);
        this.chatStreamUiService = new ChatStreamUiService(runningTurnStreamRegistry, streamBusRegistry, ownership);
        this.chatToolUiService = new ChatToolUiService(ownership, toolDialog);
        this.subAgentUiService = new SubAgentUiService(ownership, toolDialog);
        this.toolConnectionUiService = new ToolConnectionUiService(toolRegistry, Optional.of(connectionSource));
        this.chatDirectoryUiService = new ChatDirectoryUiService(ownership, directoryDialog);
        this.chatFileUiService = new ChatFileUiService(sessionFileService, sessionManagement, ownership, composer,
                fileAccess);
        this.dictationUiService = new DictationUiService(() -> transcription, ownership, runningTurnStreamRegistry,
                llmConfigService);

        streamPublisher.watchSessions();
    }

    public ChatSessionUiService chatSessionUiService() {
        return chatSessionUiService;
    }

    public ChatSettingsUiService chatSettingsUiService() {
        return chatSettingsUiService;
    }

    public TurnUiService turnUiService() {
        return turnUiService;
    }

    public RunningTurnUiService runningTurnUiService() {
        return runningTurnUiService;
    }

    public ChatStreamUiService chatStreamUiService() {
        return chatStreamUiService;
    }

    public ChatToolUiService chatToolUiService() {
        return chatToolUiService;
    }

    public SubAgentUiService subAgentUiService() {
        return subAgentUiService;
    }

    public ToolConnectionUiService toolConnectionUiService() {
        return toolConnectionUiService;
    }

    public ChatDirectoryUiService chatDirectoryUiService() {
        return chatDirectoryUiService;
    }

    public ChatFileUiService chatFileUiService() {
        return chatFileUiService;
    }

    public DictationUiService dictationUiService() {
        return dictationUiService;
    }

    public ChatStreamBusRegistry streamBusRegistry() {
        return streamBusRegistry;
    }

    public RunningTurnStreamRegistry runningTurnStreamRegistry() {
        return runningTurnStreamRegistry;
    }

    @Override
    public void close() {
        streamBusRegistry.close();
    }
}
