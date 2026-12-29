package ai.mindconnect.mcp.export.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

class InMemoryMcpExportRepositoryTest {

    private static final McpExportDefinition OFFICE =
            new McpExportDefinition("office", "Office tools.", List.of(), McpExportWorkspace.NONE);

    @Test
    void an_export_is_there_only_in_the_namespace_that_saved_it() {
        AtomicReference<String> namespace = new AtomicReference<>("sales");
        InMemoryMcpExportRepository repository = new InMemoryMcpExportRepository(
                () -> ScopeSupplier.withHome(new Namespace(namespace.get())).get());

        repository.save(OFFICE);
        namespace.set("hr");

        assertThat(repository.findByName("office")).isEmpty();
        assertThat(repository.findAll()).isEmpty();
        repository.deleteByName("office");
        namespace.set("sales");
        assertThat(repository.findAll()).containsExactly(OFFICE);
    }
}
