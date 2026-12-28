package ai.mindconnect.mcp.export.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.mcp.export.adapter.memory.InMemoryMcpExportRepository;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/** Exports are changed by who may manage them, and by anybody where the installation guards nothing. */
class LocalMcpExportAdminTest {

    private static final McpExportDefinition OFFICE = new McpExportDefinition("office", "Office tools.",
            List.of(ToolBinding.of("echo")), McpExportWorkspace.NONE);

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

    private final McpExportRepository repository = new InMemoryMcpExportRepository(List.of());

    @Test
    void who_manages_the_export_saves_and_deletes_it() {
        LocalMcpExportAdmin admin = new LocalMcpExportAdmin(repository, () -> Optional.of(guard(true)));

        admin.save(OFFICE);
        assertThat(admin.all()).containsExactly(OFFICE);
        assertThat(admin.find("office")).contains(OFFICE);
        admin.delete("office");
        assertThat(admin.all()).isEmpty();
    }

    @Test
    void who_does_not_manage_it_sees_it_and_changes_nothing() {
        repository.save(OFFICE);
        LocalMcpExportAdmin admin = new LocalMcpExportAdmin(repository, () -> Optional.of(guard(false)));

        assertThat(admin.all()).containsExactly(OFFICE);
        assertThatThrownBy(() -> admin.save(OFFICE))
                .hasMessageContaining("may not MANAGE").hasMessageContaining("office");
        assertThatThrownBy(() -> admin.delete("office")).hasMessageContaining("may not MANAGE");
        assertThat(repository.findAll()).containsExactly(OFFICE);
    }

    @Test
    void without_a_guard_the_one_user_of_the_installation_may() {
        LocalMcpExportAdmin admin = new LocalMcpExportAdmin(repository, Optional::empty);

        admin.save(OFFICE);

        assertThat(repository.findAll()).containsExactly(OFFICE);
    }
}
