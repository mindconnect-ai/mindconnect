package ai.mindconnect.agent.registry.adapter.initialdata;

import ai.mindconnect.agent.registry.port.out.RegistrySourceSeed;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.List;

/**
 * Seeds every namespace with the registries the host ships, each once. Which
 * files those are the host says: a Spring host resolves
 * {@link InitialRegistrySources#LOCATION}, a plain one names them.
 */
public final class InitialRegistrySourcesPlugin implements Plugin {

    private final List<InitialData> entries;

    public InitialRegistrySourcesPlugin(List<InitialData> entries) {
        this.entries = entries;
    }

    @Override
    public String name() {
        return "registry-sources-initial";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(RegistrySourceSeed.class, sources -> InitialRegistrySources.install(sources,
                entries, registry.get(JsonMapperFactory.class)));
    }
}
