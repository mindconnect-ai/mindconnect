package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.dictation.DictationUiService;
import ai.mindconnect.agent.chat.ui.directory.ChatDirectoryUiService;
import ai.mindconnect.agent.chat.ui.file.ChatFileUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamUiService;
import ai.mindconnect.agent.chat.ui.tool.ChatToolUiService;
import ai.mindconnect.agent.chat.ui.tool.SubAgentUiService;
import ai.mindconnect.agent.chat.ui.tool.ToolConnectionUiService;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;

import java.util.List;
import java.util.Optional;

/** Chat UI: every UI service of the chat, each built once on the parts, every one checking who owns the chat it serves. */
record ChatUiServiceSet(ChatSessionUiService chatSessionUiService, ChatSettingsUiService chatSettingsUiService,
                        TurnUiService turnUiService, RunningTurnUiService runningTurnUiService,
                        ChatStreamUiService chatStreamUiService, ChatToolUiService chatToolUiService,
                        SubAgentUiService subAgentUiService, ToolConnectionUiService toolConnectionUiService,
                        ChatDirectoryUiService chatDirectoryUiService, ChatFileUiService chatFileUiService,
                        DictationUiService dictationUiService) {

    static ChatUiServiceSet of(ChatUiInput input, ChatRuntime chatRuntime, ChatTurnAssembly turn,
                               ChatDialogAssembly dialog) {
        SessionOwnership ownership = input.sessionOwnership();
        Optional<LlmTranscriptionGateway> transcription = input.runtime().find(LlmTranscriptionGateway.class);
        return new ChatUiServiceSet(
                new ChatSessionUiService(ownership, dialog.shellPage(), dialog.lifecycle(), dialog.agentCopyEditor(),
                        chatRuntime.sessionManagement()),
                new ChatSettingsUiService(ownership, dialog.agentCopyEditor(), dialog.shellPage(), dialog.lifecycle()),
                new TurnUiService(ownership, turn.turnControl()),
                new RunningTurnUiService(input.sessionTurnService(), turn.streamBusRegistry(), ownership,
                        turn.streamPublisher(), turn.turnControl()),
                new ChatStreamUiService(turn.runningTurnStreamRegistry(), turn.streamBusRegistry(), ownership),
                new ChatToolUiService(ownership, dialog.toolDialog()),
                new SubAgentUiService(ownership, dialog.toolDialog()),
                new ToolConnectionUiService(input.runtime().get(ToolRegistry.class),
                        Optional.of(input.chatConnectionSource())),
                new ChatDirectoryUiService(ownership, dialog.directoryDialog()),
                new ChatFileUiService(input.sessionFileService(), chatRuntime.sessionManagement(),
                        ownership, dialog.composer(), dialog.fileAccess()),
                new DictationUiService(() -> transcription, ownership, turn.runningTurnStreamRegistry(),
                        input.llmConfigService()));
    }

    List<Object> all() {
        return List.of(chatSessionUiService, chatSettingsUiService, turnUiService, runningTurnUiService,
                chatStreamUiService, chatToolUiService, subAgentUiService, toolConnectionUiService,
                chatDirectoryUiService, chatFileUiService, dictationUiService);
    }
}
