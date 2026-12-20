package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.ChatUi;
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
import ai.mindconnect.agent.ui.shared.ChatHistorySource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Chat UI: makes each UI service of the {@link ChatUi} a bean of its own type, where the endpoint framework finds it. */
@Configuration(proxyBeanMethods = false)
public class ChatUiServiceConfig {

    @Bean
    ChatHistorySource chatHistorySource(ChatUi chatUi) {
        return chatUi.chatHistorySource();
    }

    @Bean
    ChatSessionUiService chatSessionUiService(ChatUi chatUi) {
        return chatUi.chatSessionUiService();
    }

    @Bean
    ChatSettingsUiService chatSettingsUiService(ChatUi chatUi) {
        return chatUi.chatSettingsUiService();
    }

    @Bean
    TurnUiService turnUiService(ChatUi chatUi) {
        return chatUi.turnUiService();
    }

    @Bean
    RunningTurnUiService runningTurnUiService(ChatUi chatUi) {
        return chatUi.runningTurnUiService();
    }

    @Bean
    ChatStreamUiService chatStreamUiService(ChatUi chatUi) {
        return chatUi.chatStreamUiService();
    }

    @Bean
    ChatToolUiService chatToolUiService(ChatUi chatUi) {
        return chatUi.chatToolUiService();
    }

    @Bean
    SubAgentUiService subAgentUiService(ChatUi chatUi) {
        return chatUi.subAgentUiService();
    }

    @Bean
    ToolConnectionUiService toolConnectionUiService(ChatUi chatUi) {
        return chatUi.toolConnectionUiService();
    }

    @Bean
    ChatDirectoryUiService chatDirectoryUiService(ChatUi chatUi) {
        return chatUi.chatDirectoryUiService();
    }

    @Bean
    ChatFileUiService chatFileUiService(ChatUi chatUi) {
        return chatUi.chatFileUiService();
    }

    @Bean
    DictationUiService dictationUiService(ChatUi chatUi) {
        return chatUi.dictationUiService();
    }
}
