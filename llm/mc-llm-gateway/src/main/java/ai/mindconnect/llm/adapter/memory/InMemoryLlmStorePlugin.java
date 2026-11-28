package ai.mindconnect.llm.adapter.memory;

import ai.mindconnect.llm.management.api.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The LLM configurations and prices kept in memory, gone with the process. */
public final class InMemoryLlmStorePlugin implements Plugin {

    private final LlmScopeSupplier scope;

    public InMemoryLlmStorePlugin(LlmScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public String name() {
        return "llm-store-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(LlmRepositoryFactory.class, () -> new InMemoryLlmRepositoryFactory(scope));
    }
}
