package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.api.service.SessionDirectoryChange;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Chat UI: what a host hands the chat — its runtime, the LLM configs as the caller may read them, its session
 * services, the ownership check, the tools the plugins offer — and, left null, the environment of the process,
 * no host links, no connections and no voice.
 */
public record ChatUiInput(ManagementRuntime runtime, LlmConfigService llmConfigService,
                          SessionTurnService sessionTurnService, SessionStarter sessionStarter,
                          SessionFileService sessionFileService, SessionDirectoryChange sessionDirectoryChange,
                          SessionOwnership sessionOwnership, Supplier<Set<String>> offeredPluginTools,
                          EnvVarResolver environment, ChatHost chatHost, ChatConnectionSource chatConnectionSource,
                          String voicePath) {

    public ChatUiInput {
        environment = environment == null ? EnvVarResolver.system() : environment;
        chatHost = chatHost == null ? ChatHost.NONE : chatHost;
        chatConnectionSource = chatConnectionSource == null ? ChatConnectionSource.NONE : chatConnectionSource;
    }

    Map<Class<?>, Object> hostServices() {
        return Map.of(LlmConfigService.class, llmConfigService, SessionTurnService.class, sessionTurnService,
                SessionStarter.class, sessionStarter, SessionFileService.class, sessionFileService,
                SessionDirectoryChange.class, sessionDirectoryChange, SessionOwnership.class, sessionOwnership,
                ChatConnectionSource.class, chatConnectionSource);
    }
}
