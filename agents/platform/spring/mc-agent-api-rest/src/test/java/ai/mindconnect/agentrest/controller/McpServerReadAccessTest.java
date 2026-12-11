package ai.mindconnect.agentrest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

/**
 * An MCP server the caller may not read is answered as one that does not exist: not listed, not opened, and
 * saving over it is a 404 — while the gateway still resolves it for the agents.
 */
class McpServerReadAccessTest {

    private volatile boolean secretHidden;

    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return !(secretHidden && what instanceof AccessResource.McpServer server && Set.of("secret", "Hidden Vault").contains(server.name()));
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

            secretHidden = false;
            assertThat(admin.findById(McpServerId.of("secret"))).get()
                    .extracting(McpServerRegistration::displayName).isEqualTo("secret");
        }
    }

    @Test
    void a_server_one_may_not_read_is_neither_listed_nor_opened_but_still_serves_the_agents() throws Exception {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.provide(AccessGuard.class, () -> guard);
            registry.install(new McpGatewayPlugin());
            registry.start();
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(new McpServerRegistration(McpServerId.of("secret"), "Hidden Vault", null, true, "vault",
                    new McpTarget.Http(URI.create("http://localhost:1/mcp"), Map.of()), null));
            admin.save(new McpServerRegistration(McpServerId.of("open"), "Open Shelf", null, true, "shelf",
                    new McpTarget.Http(URI.create("http://localhost:1/mcp"), Map.of()), null));
            secretHidden = true;
            McpGateway gateway = registry.get(McpGateway.class);
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new McpGatewayUiController(admin, gateway, null,
                            new JsonMapperFactory(List.of()), null))
                    .setControllerAdvice(new AccessDeniedAdvice()).build();

            String list = mvc.perform(get("/mcp-gateway/api")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(list).contains("Open Shelf").doesNotContain("Hidden Vault");
            String opened = mvc.perform(get("/mcp-gateway/secret")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(opened).as("the list again, as for a server that does not exist")
                    .doesNotContain("Hidden Vault").contains("Open Shelf");
            assertThat(admin.all()).extracting(McpServerRegistration::id).containsExactly(McpServerId.of("open"));
            assertThat(admin.findById(McpServerId.of("secret"))).isEmpty();
            assertThat(gateway.servers()).as("the gateway resolves servers for the agents unfiltered")
                    .extracting(info -> info.id()).contains(McpServerId.of("secret"), McpServerId.of("open"));
        }
    }

    @Test
    void refreshing_a_server_one_may_not_read_does_not_reach_it() throws Exception {
        // Only the hidden server's own address counts: the list shown afterwards asks the readable one.
        AtomicInteger reached = new AtomicInteger();
        AtomicInteger openReached = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            (exchange.getRequestURI().getPath().startsWith("/secret") ? reached : openReached).incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.provide(AccessGuard.class, () -> guard);
            registry.install(new McpGatewayPlugin());
            registry.start();
            McpRegistryAdmin admin = registry.get(McpRegistryAdmin.class);
            admin.save(new McpServerRegistration(McpServerId.of("secret"), "Hidden Vault", null, true, "vault",
                    new McpTarget.Http(URI.create(base + "/secret/mcp"), Map.of()), null));
            admin.save(new McpServerRegistration(McpServerId.of("open"), "Open Shelf", null, true, "shelf",
                    new McpTarget.Http(URI.create(base + "/open/mcp"), Map.of()), null));
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new McpGatewayUiController(admin,
                            registry.get(McpGateway.class), null, new JsonMapperFactory(List.of()), null))
                    .setControllerAdvice(new AccessDeniedAdvice()).build();
            secretHidden = true;
            reached.set(0);
            openReached.set(0);

            mvc.perform(post("/mcp-gateway/api/secret/refresh")).andExpect(status().isOk());
            assertThat(reached).as("a server one may not read is not reached").hasValue(0);

            mvc.perform(post("/mcp-gateway/api/open/refresh")).andExpect(status().isOk());
            assertThat(openReached.get()).as("one one may read is asked again right away").isPositive();
            assertThat(reached).hasValue(0);
        } finally {
            server.stop(0);
        }
    }
}
