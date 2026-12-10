package ai.mindconnect.agent.registry.adapter;

import ai.mindconnect.agent.registry.adapter.file.FileRegistrySourcePlugin;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A source names a token variable of the process, so a namespace sees and edits only its own sources. */
class FileRegistrySourcePluginTest {

    @Test
    void a_namespace_does_not_see_or_reach_the_registry_sources_of_another(@TempDir Path dir) {
        ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.withFallback(Scope.of(new Namespace("local")));
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()));
        registry.set(SharedSetting.DATA_DIRECTORY, dir);
        registry.install(new FileRegistrySourcePlugin());
        registry.start();
        RegistrySourceRepository sources = registry.get(RegistrySourceRepository.class);

        RegistrySource acmes = scope.runIn(Scope.of(new Namespace("acme")),
                () -> sources.save(RegistrySource.of("acme/agents")));

        scope.runIn(Scope.of(new Namespace("beta")), () -> {
            assertThat(sources.findAll()).isEmpty();
            assertThat(sources.findById(acmes.id())).isEmpty();
        });
        assertThat(scope.runIn(Scope.of(new Namespace("acme")), sources::findAll))
                .extracting(RegistrySource::id).containsExactly(acmes.id());
    }
}
