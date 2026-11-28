package ai.mindconnect.agent.management.adapter;

import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Agents kept in memory, gone with the process: a test, a demo. */
public final class InMemoryAgentRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "agent-repository-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(AgentRepository.class, () -> new InMemoryAgentRepository(registry.get(ScopeSupplier.class)));
    }
}
