package ai.mindconnect.agent.chat.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.chat.ui.command.builtin.BuiltInChatCommandList;
import ai.mindconnect.agent.chat.ui.common.NotAppliedToast;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.UiEndpointObjectBinder;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.ChatToolCatalog;
import ai.mindconnect.agent.chat.ui.dictation.DictationUiService;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryDialog;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryUiService;
import ai.mindconnect.agent.chat.ui.file.ChatFileUiService;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.session.ChatConversationContentLoader;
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
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.agent.ui.shared.RequiredServiceCheck;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.Facade;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

/**
 * Chat UI of one host: builds the chat's parts and its eleven UI services once, in order, from what the host hands in
 * and the runtime provides, mounts them on the host's router in the host's frame with the toasts for a refused change
 * and a too large upload, starts drawing the chats pages listen to and stops the streams when closed.
 */
@Facade
public final class ChatUi implements AutoCloseable {

    public static final String UPLOAD_TOO_LARGE = "Upload too large. Attach fewer files at once, or smaller ones.";

    public static final Set<Class<?>> REFUSALS_AS_TOAST = Set.of(ChatSessionUiService.class,
            ChatSettingsUiService.class, ChatDirectoryUiService.class, ChatToolUiService.class, SubAgentUiService.class,
            TurnUiService.class);

    public static final List<Class<?>> REQUIRED_SERVICES = List.of(ObjectMapper.class, ToolRegistry.class,
            SessionAttachmentService.class, SessionManagement.class, AgentManagement.class);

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
    private final ChatHost chatHost;
    private final UiFilter refusalAsToast = NotAppliedToast.onEveryRouteButBranchingOff();

    public ChatUi(ChatUiInput input) {
        LocalManagementRuntime runtime = input.runtime();
        RequiredServiceCheck.requireAll("The chat UI", runtime, REQUIRED_SERVICES);
        ChatRuntime chatRuntime = ChatRuntime.of(runtime);
        SessionManagement sessionManagement = chatRuntime.sessionManagement();
        AgentManagement agentManagement = chatRuntime.agentManagement();
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        ToolRegistry toolRegistry = runtime.get(ToolRegistry.class);
        Optional<LlmTranscriptionGateway> transcription = runtime.find(LlmTranscriptionGateway.class);
        LlmConfigService llmConfigService = input.llmConfigService();
        SessionAttachmentService attachmentService = runtime.get(SessionAttachmentService.class);
        SessionOwnership ownership = new SessionOwnership(runtime);
        ChatConnectionSource connectionSource = input.chatConnectionSource();
        this.chatHost = input.chatHost();

        BuiltInChatCommandList builtInCommands = new BuiltInChatCommandList();
        ChatSetup setup = new ChatSetup(llmConfigService, input.environment(), input.voicePath(), chatRuntime,
                input.chatHost(), new ConnectionChipComponent(toolRegistry, connectionSource),
                new ChatToolCatalog(toolRegistry, input.offeredPluginTools()),
                builtInCommands.catalogWith(input.contributedCommands(), runtime));

        this.streamBusRegistry = new ChatStreamBusRegistry();
        this.runningTurnStreamRegistry = new RunningTurnStreamRegistry();
        ChatConversationLoader conversationLoader = new ChatConversationLoader(chatRuntime, objectMapper,
                runningTurnStreamRegistry, streamBusRegistry, setup);
        ChatStreamPublisher streamPublisher = new ChatStreamPublisher(chatRuntime, runningTurnStreamRegistry,
                streamBusRegistry, conversationLoader, objectMapper);
        ChatTurnControl turnControl = new ChatTurnControl(streamBusRegistry, conversationLoader,
                streamPublisher);

        DefaultChat defaultChat = new DefaultChat(chatRuntime, setup);
        ChatSessionLifecycle lifecycle = new ChatSessionLifecycle(sessionManagement, defaultChat);
        ChatAgentCopyEditor agentCopyEditor = new ChatAgentCopyEditor(sessionManagement, agentManagement, setup,
                defaultChat);
        ChatShellPage shellPage = new ChatShellPage(chatRuntime, conversationLoader,
                new ChatConversationContentLoader(chatRuntime, conversationLoader, streamBusRegistry, setup),
                input.chatHost());
        ChatComposer composer = new ChatComposer(sessionManagement, agentManagement, attachmentService,
                runningTurnStreamRegistry, setup);
        SubAgentTest subAgentTest = new SubAgentTest(chatRuntime.management());
        ChatToolDialog toolDialog = new ChatToolDialog(agentCopyEditor, composer, setup, agentManagement, subAgentTest);
        ChatDirectoryDialog directoryDialog = new ChatDirectoryDialog(runtime, composer);
        builtInCommands.assemble(lifecycle, agentCopyEditor, directoryDialog, setup);

        this.chatSessionUiService = new ChatSessionUiService(ownership, shellPage, lifecycle, agentCopyEditor,
                sessionManagement);
        this.chatSettingsUiService = new ChatSettingsUiService(ownership, agentCopyEditor, shellPage, lifecycle);
        this.turnUiService = new TurnUiService(ownership, turnControl, setup.commandCatalog());
        this.runningTurnUiService = new RunningTurnUiService(ownership, turnControl, setup.commandCatalog());
        this.chatStreamUiService = new ChatStreamUiService(runningTurnStreamRegistry, streamBusRegistry, ownership);
        this.chatToolUiService = new ChatToolUiService(ownership, toolDialog);
        this.subAgentUiService = new SubAgentUiService(ownership, toolDialog);
        this.toolConnectionUiService = new ToolConnectionUiService(toolRegistry, Optional.of(connectionSource));
        this.chatDirectoryUiService = new ChatDirectoryUiService(ownership, directoryDialog);
        this.chatFileUiService = new ChatFileUiService(attachmentService, sessionManagement, ownership, composer);
        this.dictationUiService = new DictationUiService(transcription, ownership, runningTurnStreamRegistry,
                llmConfigService, composer);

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

    public List<Object> endpoints() {
        return List.of(chatSessionUiService, chatSettingsUiService, turnUiService, runningTurnUiService,
                chatStreamUiService, chatToolUiService, subAgentUiService, toolConnectionUiService,
                chatDirectoryUiService, chatFileUiService, dictationUiService);
    }

    public void mountOn(UiRouter router) {
        mountOn(router, type -> List.of(), UPLOAD_TOO_LARGE);
    }

    public void mountOn(UiRouter router, Function<Class<?>, List<UiFilter>> hostFiltersAroundEndpointsOf,
                        String uploadTooLargeMessage) {
        UiEndpointObjectBinder.bind(router, endpoints(), type -> {
            List<UiFilter> filters = new ArrayList<>(chatHost.filtersAroundChatScreens());
            filters.addAll(hostFiltersAroundEndpointsOf.apply(type));
            if (REFUSALS_AS_TOAST.contains(type)) {
                filters.add(refusalAsToast);
            }
            return filters;
        });
        router.onError(UiRequest.TooLargeException.class, tooLarge -> UiResponse.patch(UiPatch.of()
                .toast(UiToast.error(uploadTooLargeMessage).title("Upload failed").sticky())));
    }

    public UiFilter refusalAsToast() {
        return refusalAsToast;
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
