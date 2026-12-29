package ai.mindconnect.mcp.export.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import org.junit.jupiter.api.io.TempDir;
import ai.mindconnect.mcp.export.adapter.memory.InMemoryMcpExportRepository;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/** Exports are changed by who may manage them, and by anybody where the installation guards nothing. */
class LocalMcpExportAdminTest {

    private static final McpExportDefinition OFFICE = new McpExportDefinition("office", "Office tools.",
            List.of(ToolBinding.of("echo")), McpExportWorkspace.NONE);

    /** Knows {@code file_read} as a tool that can be rooted in a directory. */
    private static final ToolRegistry TOOLS = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(ToolRequest request) {
            return Optional.empty();
        }

        @Override
        public Optional<Schema> overridesSchema(String toolName) {
            return toolName.equals("file_read")
                    ? Optional.of(Schema.object().prop("baseDir", Schema.string())) : Optional.empty();
        }
    };

    /** Lets the caller read, and manage where {@code manages} says so. */
    private static AccessGuard guard(boolean manages) {
        return new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return action == AccessAction.READ || manages;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return allows(action, what);
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
                if (!allows(action, what)) {
                    throw new IllegalStateException("may not " + action + " " + what);
                }
            }
        };
    }

    private static final Namespace TEST = new Namespace("test");

    @TempDir
    Path area;

    private final McpExportRepository repository = new InMemoryMcpExportRepository(ScopeSupplier.withHome(TEST));

    private LocalMcpExportAdmin admin(Supplier<Optional<AccessGuard>> guard) {
        return new LocalMcpExportAdmin(repository, guard, new McpExportToolPolicy(() -> TOOLS),
                new McpExportCallScope(() -> TEST, () -> area));
    }

    @Test
    void who_manages_the_export_saves_and_deletes_it() {
        LocalMcpExportAdmin admin = admin(() -> Optional.of(guard(true)));

        admin.save(OFFICE);
        assertThat(admin.all()).containsExactly(OFFICE);
        assertThat(admin.find("office")).contains(OFFICE);
        admin.delete("office");
        assertThat(admin.all()).isEmpty();
    }

    @Test
    void who_does_not_manage_it_sees_it_and_changes_nothing() {
        repository.save(OFFICE);
        LocalMcpExportAdmin admin = admin(() -> Optional.of(guard(false)));

        assertThat(admin.all()).containsExactly(OFFICE);
        assertThatThrownBy(() -> admin.save(OFFICE))
                .hasMessageContaining("may not MANAGE").hasMessageContaining("office");
        assertThatThrownBy(() -> admin.delete("office")).hasMessageContaining("may not MANAGE");
        assertThat(repository.findAll()).containsExactly(OFFICE);
    }

    @Test
    void without_a_guard_the_one_user_of_the_installation_may() {
        LocalMcpExportAdmin admin = admin(Optional::empty);

        admin.save(OFFICE);

        assertThat(repository.findAll()).containsExactly(OFFICE);
    }

    @Test
    void an_export_without_a_workspace_is_not_saved_with_a_tool_that_works_in_a_directory() {
        LocalMcpExportAdmin admin = admin(Optional::empty);
        List<ToolBinding> tools = List.of(ToolBinding.of("echo"), ToolBinding.of("read").forTool("file_read"));

        assertThatThrownBy(() -> admin.save(new McpExportDefinition("office", "", tools, McpExportWorkspace.NONE)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("read").hasMessageContaining("workspace");
        admin.save(new McpExportDefinition("office", "", tools, McpExportWorkspace.PER_USER));

        assertThat(repository.findAll()).hasSize(1);
    }

    @Test
    void a_deleted_export_leaves_no_workspace_to_an_export_of_its_name() throws IOException {
        LocalMcpExportAdmin admin = admin(Optional::empty);
        McpExportDefinition shared = new McpExportDefinition("office", "", List.of(), McpExportWorkspace.SHARED);
        admin.save(shared);
        Path workspace = new McpExportCallScope(() -> TEST, () -> area).of(shared, UserId.of("ada"))
                .directories().workingDirectory().orElseThrow();
        Files.writeString(workspace.resolve("notes.txt"), "of the first export");

        admin.delete("office");
        admin.delete("../..");

        assertThat(workspace).doesNotExist();
        assertThat(area).exists();
    }
}
