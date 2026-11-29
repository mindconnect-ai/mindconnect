package ai.mindconnect.cli.agentclient;

import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import org.springframework.stereotype.Component;
import ai.mindconnect.plugin.PluginRegistry;

/** The clients of local mode: on the runtime the application built. */
@Component
public class LocalClientFactory {

    private final PluginRegistry registry;
    private final LlmConfigRepository llmConfigRepository;

    public LocalClientFactory(PluginRegistry registry, LlmConfigRepository llmConfigRepository) {
        this.registry = registry;
        this.llmConfigRepository = llmConfigRepository;
    }

    public AgentClient createAgentClient() {
        return new LocalAgentClient(registry);
    }

    public LlmConfigRepository getLlmConfigRepository() {
        return llmConfigRepository;
    }
}
