package ai.mindconnect.mcp.gateway.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Registering, changing and deleting an MCP server asks the installation's access guard for
 * {@code MANAGE} on it, with how it runs: here, as the default rules have it for a namespace's manager, a
 * remote server may be managed and one that runs on the host may not.
 */
class McpRegistryAccessTest {

    private final List<AccessResource> asked = new CopyOnWriteArrayList<>();
    private final List<String> told = new CopyOnWriteArrayList<>();
    /** Whether the server named {@code secret} is hidden from whoever the work runs for. */
    private volatile boolean secretHidden;

    /** A manager's guard: everything but a server that runs on the host. */
    private final AccessGuard managers = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            asked.add(what);
            return !(what instanceof AccessResource.McpServer server
                    && (server.runsOnHost() || secretHidden && server.name().equals("secret")));
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return allows(action, what);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local().withUser(UserId.of("carol"))), action, what);
            }
        }
    };

    /** What keeps the grants with the servers' names: here, what it was told, and whether the guard was asked about just that. */
    private final AccessGrantFollower follower = new AccessGrantFollower() {
        @Override
        public void onRenamed(AccessResource from, AccessResource to) {
            told.add("renamed " + AccessResource.McpServer.class.cast(from).name() + " to "
                    + AccessResource.McpServer.class.cast(to).name() + asked(from) + asked(to));
        }

        @Override
        public void onDeleted(AccessResource what) {
            told.add("deleted " + AccessResource.McpServer.class.cast(what).name() + asked(what));
        }

        private String asked(AccessResource what) {
            return asked.contains(what) ? "" : " (not asked: " + what + ")";
        }
    };

    private PluginRegistry registry(boolean guarded) {
        PluginRegistry registry = new DefaultPluginRegistry();
        if (guarded) {
            registry.provide(AccessGuard.class, () -> managers);
            registry.provide(AccessGrantFollower.class, () -> follower);
        }
        registry.add(new McpGatewayPlugin());
        registry.start();
        return registry;
    }

    @Test
    void a_manager_registers_and_deletes_a_remote_server() {
        try (PluginRegistry registry = registry(true)) {
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);

            admin.save(remote("wiki"));
            admin.delete(McpServerId.of("wiki"));

            assertThat(admin.all()).isEmpty();
            assertThat(asked).contains(AccessResource.McpServer.of("wiki", AccessResource.McpServer.Transport.REMOTE));
        }
    }

    @Test
    void a_server_that_runs_on_the_host_is_refused_and_not_stored() {
        try (PluginRegistry registry = registry(true)) {
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);

            assertThatThrownBy(() -> admin.save(process("shell"))).isInstanceOf(AccessDeniedException.class)
                    .hasMessageContaining("may not manage McpServer[name=shell, transport=PROCESS]");
            assertThatThrownBy(() -> admin.probe(process("shell"))).isInstanceOf(AccessDeniedException.class);
            assertThat(admin.all()).isEmpty();
        }
    }

    @Test
    void a_remote_server_may_not_be_turned_into_one_that_runs_on_the_host() {
        try (PluginRegistry registry = registry(true)) {
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(remote("wiki"));

            assertThatThrownBy(() -> admin.save(process("wiki"))).isInstanceOf(AccessDeniedException.class);
            assertThat(admin.findById(McpServerId.of("wiki")).orElseThrow().target())
                    .isInstanceOf(McpTarget.Http.class);
        }
    }

    @Test
    void a_server_renamed_or_deleted_is_told_to_the_follower_so_its_grants_go_along() {
        try (PluginRegistry registry = registry(true)) {
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(remote("wiki"));
            McpServerRegistration wiki = admin.findById(McpServerId.of("wiki")).orElseThrow();

            admin.save(new McpServerRegistration(wiki.id(), "Team wiki", wiki.description(), wiki.enabled(),
                    wiki.toolNamePrefix(), wiki.target(), null));
            admin.delete(McpServerId.of("wiki"));

            assertThat(told).containsExactly("renamed wiki to Team wiki", "deleted Team wiki");
        }
    }

    @Test
    void without_an_access_guard_nothing_is_asked() {
        try (PluginRegistry registry = registry(false)) {
            registry.get(McpRegistryAdmin.class).save(process("shell"));

            assertThat(registry.get(McpRegistryAdmin.class).all()).hasSize(1);
            assertThat(asked).isEmpty();
        }
    }

    @Test
    void a_rename_needs_manage_on_the_stored_and_on_the_new_name() {
        try (PluginRegistry registry = registry(true)) {
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(remote("wiki"));
            McpServerRegistration wiki = admin.findById(McpServerId.of("wiki")).orElseThrow();
            asked.clear();

            admin.save(new McpServerRegistration(wiki.id(), "Team wiki", wiki.description(), wiki.enabled(),
                    wiki.toolNamePrefix(), wiki.target(), null));

            assertThat(asked).contains(AccessResource.McpServer.of("wiki", AccessResource.McpServer.Transport.REMOTE),
                    AccessResource.McpServer.of("Team wiki", AccessResource.McpServer.Transport.REMOTE));
        }
    }

    @Test
    void a_server_one_may_not_read_is_not_there_to_list_find_change_refresh_or_delete() {
        try (PluginRegistry registry = registry(true)) {
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(remote("secret"));
            secretHidden = true;
            told.clear();

            assertThatThrownBy(() -> admin.save(new McpServerRegistration(McpServerId.of("secret"), "mine", null,
                    true, "mine", new McpTarget.Http(URI.create("http://localhost:1/mcp"), Map.of()), null)))
                    .isInstanceOf(NotFoundException.class).hasMessage("MCP server not found: secret");
            admin.refresh(McpServerId.of("secret"));
            admin.delete(McpServerId.of("secret"));

            assertThat(admin.all()).as("nor listed").isEmpty();
            assertThat(admin.findById(McpServerId.of("secret"))).as("nor found").isEmpty();
            secretHidden = false;
            assertThat(admin.findById(McpServerId.of("secret"))).get()
                    .extracting(McpServerRegistration::displayName).isEqualTo("secret");
            assertThat(told).isEmpty();
        }
    }

    private static McpServerRegistration remote(String id) {
        return new McpServerRegistration(McpServerId.of(id), id, null, true, id,
                new McpTarget.Http(URI.create("http://localhost:1/mcp"), Map.of()), null);
    }

    private static McpServerRegistration process(String id) {
        return new McpServerRegistration(McpServerId.of(id), id, null, true, id,
                new McpTarget.Process(List.of("echo", "hi"), Map.of()), null);
    }
}
