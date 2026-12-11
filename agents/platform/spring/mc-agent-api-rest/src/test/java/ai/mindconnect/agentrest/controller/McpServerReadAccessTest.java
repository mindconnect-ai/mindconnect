package ai.mindconnect.agentrest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.admin.ui.McpGatewayUiController;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.plugin.McpGatewayPlugin;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** Saving over an MCP server the caller may not read is answered as for one that does not exist: 404. */
class McpServerReadAccessTest {

    private volatile boolean secretHidden;

    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return !(secretHidden && what instanceof AccessResource.McpServer server && server.name().equals("secret"));
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return allows(action, what);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
            }
        }
    };

    @Test
    void saving_over_a_server_one_may_not_read_is_not_found() throws Exception {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.provide(AccessGuard.class, () -> guard);
            registry.install(new McpGatewayPlugin());
            registry.start();
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(new McpServerRegistration(McpServerId.of("secret"), "secret", null, true, "secret",
                    new McpTarget.Http(URI.create("http://localhost:1/mcp"), Map.of()), null));
            secretHidden = true;
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new McpGatewayUiController(admin,
                            registry.get(McpGateway.class), null, new JsonMapperFactory(List.of()), null))
                    .setControllerAdvice(new AccessDeniedAdvice()).build();

            mvc.perform(post("/mcp-gateway/api/secret/save").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"displayName\":\"mine\",\"toolNamePrefix\":\"secret\","
                                    + "\"target\":\"{\\\"type\\\":\\\"http\\\",\\\"url\\\":\\\"http://localhost:2/mcp\\\"}\"}"))
                    .andExpect(status().isNotFound());

            assertThat(admin.findById(McpServerId.of("secret"))).get()
                    .extracting(McpServerRegistration::displayName).isEqualTo("secret");
        }
    }
}
