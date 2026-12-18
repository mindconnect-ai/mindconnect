package ai.mindconnect.agent.management.agent;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Offers the {@link AgentEditingService} over the registry's agent management, as the access plugin decorates it
 * where it is installed.
 */
public final class AgentEditingPlugin implements Plugin {

    @Override
    public String name() {
        return "agent-editing";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(AgentEditingService.class, () -> new DefaultAgentEditingService(registry));
    }
}
