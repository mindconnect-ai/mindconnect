package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Chat UI: what a host hands the chat — its runtime, the LLM configs as the caller may read them, the tools the
 * plugins offer and the composer's commands they contribute — and, left null, the environment of the process, no host links, no connections and no voice.
 */
public record ChatUiInput(LocalManagementRuntime runtime, LlmConfigService llmConfigService,
                          Supplier<Set<String>> offeredPluginTools,
                          Supplier<List<ChatCommand>> contributedCommands,
                          EnvVarResolver environment, ChatHost chatHost, ChatConnectionSource chatConnectionSource,
                          String voicePath) {

    public ChatUiInput {
        environment = environment == null ? EnvVarResolver.system() : environment;
        chatHost = chatHost == null ? ChatHost.NONE : chatHost;
        chatConnectionSource = chatConnectionSource == null ? ChatConnectionSource.NONE : chatConnectionSource;
    }
}
