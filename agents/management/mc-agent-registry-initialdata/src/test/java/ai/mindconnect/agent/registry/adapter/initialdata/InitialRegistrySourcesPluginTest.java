package ai.mindconnect.agent.registry.adapter.initialdata;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.registry.adapter.file.FileRegistrySourceRepository;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An application ships its registries as files under
 * {@code initial-data/registries/}; a start installs the ones not configured yet.
 */
class InitialRegistrySourcesPluginTest {

    private static final List<InitialData> ENTRIES = InitialData.fromClasspath(
            InitialRegistrySourcesPluginTest.class.getClassLoader(), List.of("initial-data-test/registries/acme-agents.json"));
    private static final RegistrySourceId ID = RegistrySourceId.of("acme-agents");

    @Test
    void a_shipped_registry_is_installed_under_its_file_name(@TempDir Path dir) {
        FileRegistrySourceRepository repository = new FileRegistrySourceRepository(dir, ScopeSupplier.withHome(Namespace.DEFAULT), new JsonMapperFactory(List.of()));

        assertThat(new InitialRegistrySourcesPlugin(ENTRIES).seed(repository, new JsonMapperFactory(List.of()))).containsExactly("acme-agents");

        RegistrySource source = repository.findById(ID).orElseThrow();
        assertThat(source.coordinates()).isEqualTo("acme/agents@v1.0.0");
        assertThat(source.enabled()).isTrue();
        assertThat(repository.findAll()).hasSize(1);
    }

    @Test
    void a_registry_already_configured_keeps_what_the_operator_made_of_it(@TempDir Path dir) {
        FileRegistrySourceRepository repository = new FileRegistrySourceRepository(dir, ScopeSupplier.withHome(Namespace.DEFAULT), new JsonMapperFactory(List.of()));
        new InitialRegistrySourcesPlugin(ENTRIES).seed(repository, new JsonMapperFactory(List.of()));
        repository.save(repository.findById(ID).orElseThrow().withEnabled(false));

        assertThat(new InitialRegistrySourcesPlugin(ENTRIES).seed(repository, new JsonMapperFactory(List.of()))).isEmpty();

        assertThat(repository.findById(ID).orElseThrow().enabled()).isFalse();
    }
}
