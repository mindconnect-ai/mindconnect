package ai.mindconnect.mcp.gateway.admin.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.api.rest.controller.AccessDeniedAdvice;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.plugin.McpGatewayPlugin;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;

/**
 * An MCP server the caller may not read is answered as one that does not exist: not listed, not opened, and
 * saving over it is a 404 — while the gateway still resolves it for the agents.
 */
class McpServerReadAccessTest {

    private volatile boolean secretHidden;

    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return !(secretHidden && what instanceof AccessResource.McpServer server
                    && Set.of("secret", "Hidden Vault").contains(server.name()));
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

    private static McpServerUiService screens(PluginRegistry registry) {
        return new McpServerUiService(registry.get(McpRegistryAdmin.class), registry.get(McpGateway.class), null,
                new JsonMapperFactory(List.of()), null);
    }

    /** The screens on Spring MVC, with the host's answer to a refusal, as the app serves them. */
    private static MockMvc http(McpServerUiService screens) {
        StaticWebApplicationContext context = new StaticWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.registerSingleton("accessDeniedAdvice", AccessDeniedAdvice.class);
        context.refresh();
        ExceptionHandlerExceptionResolver refusals = new ExceptionHandlerExceptionResolver();
        refusals.setApplicationContext(context);
        refusals.afterPropertiesSet();
        return MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(new UiRouter().add(McpServerBinding.bind(
                screens)))).setHandlerExceptionResolvers(refusals).build();
    }

    private static String json(Object value) throws Exception {
        return new ObjectMapper().writeValueAsString(value);
    }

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

            http(screens(registry)).perform(post("/mcp-gateway/api/secret/save").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"displayName\":\"mine\",\"toolNamePrefix\":\"secret\","
                                    + "\"target\":\"{\\\"type\\\":\\\"http\\\",\\\"url\\\":\\\"http://localhost:2/mcp\\\"}\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(content().string("There is no MCP server secret"));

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
            McpServerUiService screens = screens(registry);

            assertThat(json(screens.list())).contains("Open Shelf").doesNotContain("Hidden Vault");
            assertThat(screens.edit("secret")).isInstanceOf(UiResponse.NotFound.class);
            assertThat(admin.all()).extracting(McpServerRegistration::id).containsExactly(McpServerId.of("open"));
            assertThat(admin.findById(McpServerId.of("secret"))).isEmpty();
            assertThat(gateway.servers()).as("the gateway resolves servers for the agents unfiltered")
                    .extracting(info -> info.id()).contains(McpServerId.of("secret"), McpServerId.of("open"));
        }
    }

    @Test
    void refreshing_a_server_one_may_not_read_does_not_reach_it() throws Exception {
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
            McpServerUiService screens = screens(registry);
            secretHidden = true;
            reached.set(0);
            openReached.set(0);

            assertThat(screens.refresh("secret")).isInstanceOf(UiResponse.NotFound.class);
            assertThat(reached).as("a server one may not read is not reached").hasValue(0);

            screens.refresh("open");
            assertThat(openReached.get()).as("one one may read is asked again right away").isPositive();
            assertThat(reached).hasValue(0);
        } finally {
            server.stop(0);
        }
    }
}
