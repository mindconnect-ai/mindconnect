package ai.mindconnect.agent.registry.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;

class InMemoryRegistrySourceRepositoryTest {

    @Test
    void eachNamespaceSeesOnlyItsOwnSources() {
        AtomicReference<Namespace> current = new AtomicReference<>(new Namespace("acme"));
        ScopeSupplier scope = () -> Scope.of(current.get());
        InMemoryRegistrySourceRepository repository = new InMemoryRegistrySourceRepository(scope);
        RegistrySource acmes = repository.save(RegistrySource.of("acme/agents"));

        current.set(new Namespace("globex"));
        assertThat(repository.findAll()).isEmpty();
        assertThat(repository.findById(acmes.id())).isEmpty();
        repository.deleteById(acmes.id());

        current.set(new Namespace("acme"));
        assertThat(repository.findAll()).containsExactly(acmes);
    }
}
