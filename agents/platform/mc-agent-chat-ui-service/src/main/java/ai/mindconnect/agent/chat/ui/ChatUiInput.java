package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Chat UI: what a host hands the chat — its runtime, the LLM configs as the caller may read them, its session
 * services, the tools the plugins offer — and, left null, the environment of the process,
 * no host links, no connections and no voice.
 */
public record ChatUiInput(LocalManagementRuntime runtime, LlmConfigService llmConfigService,
                          SessionAttachmentService sessionAttachmentService,
                          SessionChatStoreService sessionChatStoreService,
                          Supplier<Set<String>> offeredPluginTools,
                          EnvVarResolver environment, ChatHost chatHost, ChatConnectionSource chatConnectionSource,
                          String voicePath) {

    public ChatUiInput {
        environment = environment == null ? EnvVarResolver.system() : environment;
        chatHost = chatHost == null ? ChatHost.NONE : chatHost;
        chatConnectionSource = chatConnectionSource == null ? ChatConnectionSource.NONE : chatConnectionSource;
    }
}
