package ai.mindconnect.agent.management.vectorstore;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Offers the {@link VectorStoreEditingService} over the registry's vector store service and file store, as the
 * access plugin decorates them where it is installed.
 */
public final class VectorStoreEditingPlugin implements Plugin {

    @Override
    public String name() {
        return "vector-store-editing";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(VectorStoreEditingService.class, () -> new DefaultVectorStoreEditingService(registry));
    }
}
