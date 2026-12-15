package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.management.agent.DefaultAgentEditingService;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.agent.admin.ui.agent.AgentToolBinding;
import ai.mindconnect.agent.admin.ui.agent.AgentBinding;
import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.admin.ui.agent.AgentFormComponent;
import ai.mindconnect.agent.admin.ui.agent.AgentDetailLoader;
import ai.mindconnect.agent.admin.ui.agent.AgentToolUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.scope.TenantScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What the agent screens' endpoints answer over HTTP, through the Spring adapter, when they refuse: 404 for an agent
 * or a session that is not there for the caller, 400 for an agent without a name or a form value of the wrong shape,
 * both without a body.
 */
class AgentUiEndpointTest {

    private static final SessionId ALICES = SessionId.of("s1");

    private final ObjectMapper json = new ObjectMapper();
    private ManagedAgent scout;
    private SessionManagement sessions;
    private UserId caller = UserId.of("alice");
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ScopeSupplier namespace = ScopeSupplier.withHome(new Namespace("test"));
        var agentRepository = new InMemoryAgentRepository(namespace);
        var sessionRepository = new InMemorySessionRepository(namespace);
        var store = new DefaultSessionStore(sessionRepository,
                new InMemorySessionMessageRepository(namespace, java.time.Clock.systemUTC()));
        AgentManagement agents = new RepositoryAgentManagement(agentRepository);
        sessions = new RepositorySessionManagement(sessionRepository, store, agentRepository,
                SessionDirectoryPolicy.unrestricted(), LifecycleWithoutRuntime.over(sessionRepository),
                ScopeSupplier.local());
        AgentDefinition definition = AgentDefinition.of("Scout", "any").withDescription("A test agent")
                .withInstructions("prompt").withMaxRounds(5);
        scout = agents.create(ManagedAgent.of(definition));
        store.insert(new Session(ALICES, UserId.of("alice"), Optional.empty(), definition, Map.of(),
                Instant.parse("2026-11-01T00:00:00Z")));

        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> agents);
        registry.provide(SessionManagement.class, () -> sessions);
        registry.provide(AccessGuard.class, RegistryRuntime::ownerWrites);
        registry.start();
        LocalManagementRuntime runtime = RegistryRuntime.over(registry);
        var service = new AgentUiService(new DefaultAgentEditingService(registry),
                new DefaultLlmConfigService(new InMemoryLlmConfigRepository(TenantScope.local()),
                        new InMemoryLlmPriceRepository(TenantScope.local())),
                json, runtime,
                new AgentDetailLoader(runtime, List::of, new UserMemoryAdminUiService(runtime),
                        new JsonMapperFactory(List.of()), (binding, owner) -> Optional.empty(),
                        new SessionOwnership(runtime)),
                TestAccess.none());
        // The tools screen on an agent that is gone by the time its tools are saved: found once, then no more.
        PluginRegistry vanishing = new DefaultPluginRegistry();
        AgentManagement once = foundOnce(agents);
        vanishing.provide(AgentManagement.class, () -> once);
        vanishing.provide(SessionManagement.class, () -> sessions);
        vanishing.provide(AccessGuard.class, RegistryRuntime::ownerWrites);
        vanishing.start();
        LocalManagementRuntime vanishingRuntime = RegistryRuntime.over(vanishing);
        ToolRegistry noTools = (binding, owner) -> Optional.empty();
        var mappers = new JsonMapperFactory(List.of());
        var tools = new AgentToolUiService(new DefaultAgentEditingService(vanishing), noTools, json,
                new AgentDetailLoader(vanishingRuntime, List::of, new UserMemoryAdminUiService(vanishingRuntime), mappers,
                        noTools, new SessionOwnership(vanishingRuntime)), mappers);
        var router = AdminUi.answerRefusals(new UiRouter()
                .add(AgentBinding.bind(service))
                .add(AgentToolBinding.bind(tools)));
        UiRequestCustomizer theCaller = (http, request) -> request.value(UserId.class, () -> caller);
        mvc = MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(router, List.of(theCaller))).build();
    }

    @Test
    void someoneElsesSessionIsNotFound_withoutABody() throws Exception {
        caller = UserId.of("bob");

        mvc.perform(delete("/admin/agents/" + scout.id().value() + "/sessions/" + ALICES.value()))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void theOwnerDeletesTheirSession() throws Exception {
        mvc.perform(delete("/admin/agents/" + scout.id().value() + "/sessions/" + ALICES.value()))
                .andExpect(status().isOk());
    }

    @Test
    void anAgentThatIsNotThereIsNotFound_withoutABody() throws Exception {
        mvc.perform(get("/admin/agents/nobody/edit")).andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
        mvc.perform(get("/admin/agents/nobody")).andExpect(status().isNotFound());
    }

    @Test
    void aMemorySettingThatIsNoJsonIsABadRequest_withoutABody() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Scout", AgentFormComponent.MEMORY_CONFIG, "{not json"));

        mvc.perform(put("/admin/agents/" + scout.id().value()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void anAgentWithoutANameIsABadRequest_withoutABody() throws Exception {
        mvc.perform(post("/admin/agents").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void anAgentDeletedWhileItsToolIsRemovedIsNotFound_withoutABody() throws Exception {
        mvc.perform(delete("/admin/agents/" + scout.id().value() + "/tools/t1"))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    /** {@code agents}, but an agent found by its id is deleted right after: the next one to ask finds it gone. */
    private static AgentManagement foundOnce(AgentManagement agents) {
        return (AgentManagement) java.lang.reflect.Proxy.newProxyInstance(AgentManagement.class.getClassLoader(),
                new Class<?>[]{AgentManagement.class}, (proxy, method, args) -> {
                    Object result;
                    try {
                        result = method.invoke(agents, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (method.getName().equals("findAgentById")) agents.delete((ai.mindconnect.agent.AgentId) args[0]);
                    return result;
                });
    }
}
