package ai.mindconnect.agent.tools.usermemory.adapter;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.usermemory.UserMemoryRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** What the agents remember of their users, kept in memory, gone with the process. */
public final class InMemoryUserMemoryRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "user-memory-repository-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(UserMemoryRepository.class, () -> new InMemoryUserMemoryRepository(registry.get(ScopeSupplier.class)));
    }
}
