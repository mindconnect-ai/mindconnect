package ai.mindconnect.mcp.export.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/** Exports survive as files of the namespace they were saved in, with their tools as they were bound. */
class FileMcpExportRepositoryTest {

    @TempDir
    Path storage;

    private final ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(new Namespace("acme"));

    private FileMcpExportRepository repository() {
        return new FileMcpExportRepository(storage, scope, new ObjectMapper());
    }

    private static final McpExportDefinition OFFICE = new McpExportDefinition("office", "Office tools.",
            List.of(ToolBinding.of("say").forTool("echo").withFixedParameters(Map.of("loud", true)), ToolBinding.of("read")),
            McpExportWorkspace.PER_USER);

    @Test
    void an_export_is_read_back_as_it_was_saved_by_a_repository_made_anew() {
        repository().save(OFFICE);

        assertThat(repository().findByName("office")).contains(OFFICE);
        assertThat(repository().findAll()).containsExactly(OFFICE);
        assertThat(storage.resolve("acme/system/mcp-exports/office.json")).isRegularFile();
    }

    @Test
    void an_export_belongs_to_the_namespace_of_the_call_and_is_gone_once_deleted() {
        repository().save(OFFICE);

        scope.runIn(Scope.of(new Namespace("other")), () -> assertThat(repository().findAll()).isEmpty());
        repository().deleteByName("../office");
        assertThat(repository().findAll()).hasSize(1);
        repository().deleteByName("office");
        assertThat(repository().findAll()).isEmpty();
    }

    @Test
    void a_file_that_is_no_export_is_left_out_and_the_others_stay() throws IOException {
        repository().save(OFFICE);
        Files.writeString(storage.resolve("acme/system/mcp-exports/broken.json"), "{\"name\": \"Not A Name\"}");

        assertThat(repository().findAll()).containsExactly(OFFICE);
    }
}
