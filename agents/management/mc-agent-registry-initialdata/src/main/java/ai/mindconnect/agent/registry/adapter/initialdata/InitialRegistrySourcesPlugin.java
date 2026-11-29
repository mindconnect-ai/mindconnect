package ai.mindconnect.agent.registry.adapter.initialdata;

import ai.mindconnect.agent.registry.port.out.RegistrySourceSeed;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Seeds every namespace with the registries the class path brings, each once. */
public final class InitialRegistrySourcesPlugin implements Plugin {

    @Override
    public String name() {
        return "registry-sources-initial";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(RegistrySourceSeed.class, sources -> InitialRegistrySources.install(sources,
                InitialRegistrySources.LOCATION, registry.get(JsonMapperFactory.class)));
    }
}
