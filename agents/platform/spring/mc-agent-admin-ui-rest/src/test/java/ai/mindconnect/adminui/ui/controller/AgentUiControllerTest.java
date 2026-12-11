package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.LifecycleWithoutRuntime;
import ai.mindconnect.adminui.service.ToolTestService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.adminui.ui.component.AgentFormComponent;
import ai.mindconnect.adminui.ui.service.AgentDetailView;
import ai.mindconnect.adminui.ui.service.AgentToolUiService;
import ai.mindconnect.adminui.ui.service.AgentUiService;
import ai.mindconnect.adminui.ui.service.TestAccess;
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
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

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
 * What the agent screens answer over HTTP when they refuse: 404 for an agent or a session that is not there for
 * the caller, 400 for an agent without a name or a form value of the wrong shape, both without a body.
 */
class AgentUiControllerTest {

    private static final SessionId ALICES = SessionId.of("s1");

    private final ObjectMapper json = new ObjectMapper();
    private ManagedAgent scout;
    private SessionManagement sessions;
    private UserId caller = UserId.of("alice");
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ScopeSupplier namespace = ScopeSupplier.fixed(new Namespace("test"));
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
        registry.start();
        var service = new AgentUiService(registry,
                new DefaultLlmConfigService(new InMemoryLlmConfigRepository(TenantScope.local()),
                        new InMemoryLlmPriceRepository(TenantScope.local())),
                json, Optional::empty,
                new AgentDetailView(registry, Optional::empty, new JsonMapperFactory(List.of()),
                        (binding, owner) -> Optional.empty()),
                TestAccess.none());
        // The tools screen on an agent that is gone by the time its tools are saved: found once, then no more.
        PluginRegistry vanishing = new DefaultPluginRegistry();
        AgentManagement once = foundOnce(agents);
        vanishing.provide(AgentManagement.class, () -> once);
        vanishing.provide(SessionManagement.class, () -> sessions);
        vanishing.start();
        ToolRegistry noTools = (binding, owner) -> Optional.empty();
        var mappers = new JsonMapperFactory(List.of());
        var tools = new AgentToolUiController(new AgentToolUiService(vanishing, noTools,
                new ToolTestService(noTools, mappers), json, new AgentDetailView(vanishing, Optional::empty, mappers, noTools),
                mappers));
        mvc = MockMvcBuilders.standaloneSetup(new AgentUiController(service), tools)
                .setControllerAdvice(new UiServiceAdvice())
                .setCustomArgumentResolvers(new CallerResolver())
                .build();
    }

    @Test
    void someoneElsesSessionIsNotFound_withoutABody() throws Exception {
        caller = UserId.of("bob");

        mvc.perform(delete("/admin/api/agents/" + scout.id().value() + "/sessions/" + ALICES.value()))
                .andExpect(status().isNotFound()).andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void theOwnerDeletesTheirSession() throws Exception {
        mvc.perform(delete("/admin/api/agents/" + scout.id().value() + "/sessions/" + ALICES.value()))
                .andExpect(status().isOk());
    }

    @Test
    void anAgentThatIsNotThereIsNotFound_withoutABody() throws Exception {
        mvc.perform(get("/admin/api/agents/nobody/edit")).andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
        mvc.perform(get("/admin/api/agents/nobody")).andExpect(status().isNotFound());
    }

    @Test
    void aMemorySettingThatIsNoJsonIsABadRequest_withoutABody() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Scout", AgentFormComponent.MEMORY_CONFIG, "{not json"));

        mvc.perform(put("/admin/api/agents/" + scout.id().value()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void anAgentWithoutANameIsABadRequest_withoutABody() throws Exception {
        mvc.perform(post("/admin/api/agents").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    @Test
    void anAgentDeletedWhileItsToolIsRemovedIsNotFound_withoutABody() throws Exception {
        mvc.perform(delete("/admin/api/agents/" + scout.id().value() + "/tools/t1"))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
    }

    /** {@code agents}, but an agent is found by its id only the first time it is asked for. */
    private static AgentManagement foundOnce(AgentManagement agents) {
        java.util.concurrent.atomic.AtomicBoolean asked = new java.util.concurrent.atomic.AtomicBoolean();
        return (AgentManagement) java.lang.reflect.Proxy.newProxyInstance(AgentManagement.class.getClassLoader(),
                new Class<?>[]{AgentManagement.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findAgentById") && asked.getAndSet(true)) return Optional.empty();
                    return method.invoke(agents, args);
                });
    }

    /** The caller of the test as the {@code @CurrentUser} parameter. */
    private final class CallerResolver implements HandlerMethodArgumentResolver {

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.getParameterType().equals(UserId.class);
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                      NativeWebRequest request, WebDataBinderFactory binders) {
            return caller;
        }
    }
}
