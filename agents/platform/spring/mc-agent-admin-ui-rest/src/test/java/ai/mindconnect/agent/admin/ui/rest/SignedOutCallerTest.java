package ai.mindconnect.agent.admin.ui.rest;


import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.admin.ui.skill.SkillBinding;
import ai.mindconnect.agent.admin.ui.session.SessionUsageBinding;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceGroupBinding;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceGroupUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUsageUiService;
import ai.mindconnect.agent.admin.ui.skill.SkillUiService;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.agent.admin.session.CallerSessionAccess;
import ai.mindconnect.agent.admin.service.NoSessionManagement;
import ai.mindconnect.agent.admin.session.SessionCostService;
import ai.mindconnect.agent.admin.service.SessionServiceStub;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.api.service.auth.CurrentUserResolver;
import ai.mindconnect.agent.api.service.skill.SkillEditingService;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A request nobody is signed in for is answered with 401 by the screens that
 * work on the caller's own things, not with a failure inside the handler: their
 * endpoints ask for the caller {@link AdminUiEndpointConfig} puts into the request.
 * One that never asks answers as usual.
 */
class SignedOutCallerTest {

    private static final AgentId AGENT_ID = AgentId.of("11111111-2222-3333-4444-555555555555");

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CurrentUserResolver noCaller = Optional::empty;
        CurrentCaller nobody = new CurrentCaller(() -> Optional.of(noCaller), true, "dev");

        SkillRepository repository = new InMemorySkillRepository(ScopeSupplier.local());
        var skills = new SkillUiService(new SkillEditingService(repository, () -> Optional.of(UserSkillDirectory.of("off"))),
                TestAccess.none());

        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, OneAgent::new);
        registry.provide(SessionManagement.class, NoSessionManagement::new);
        registry.start();
        var costs = new SessionCostService(new SessionServiceStub(),
                new ai.mindconnect.llm.management.service.DefaultLlmCostService(new InMemoryLlmPriceRepository(
                        TenantScope.local()), new InMemoryLlmConfigRepository(TenantScope.local())));
        var usage = new SessionUsageUiService(registry, costs,
                new CallerSessionAccess(new SessionAccess(registry,
                        new CallerAccess(registry)), nobody));
        NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        var groups = new NamespaceGroupUiService(
                TestAccess.accessService(namespaces, () -> Scope.of(Namespace.DEFAULT)), namespaces);

        var router = AdminUiEndpointConfig.refusals(new UiRouter().add(SkillBinding.bind(skills))
                .add(SessionUsageBinding.bind(usage)).add(NamespaceGroupBinding.bind(groups)));
        mvc = MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(router,
                List.of(new AdminUiEndpointConfig().callerOfTheRequest(nobody)))).build();
    }

    @Test
    void theSkillsScreenAsksForASignIn() throws Exception {
        mvc.perform(get("/admin/skills")).andExpect(status().isUnauthorized());
    }

    @Test
    void theUsageOfAnAgentsSessionsAsksForASignIn() throws Exception {
        mvc.perform(get("/admin/agents/" + AGENT_ID.value() + "/usage")).andExpect(status().isUnauthorized());
    }

    @Test
    void aNewGroupAsksForASignIn() throws Exception {
        mvc.perform(get("/admin/namespaces/acme/groups/new")).andExpect(status().isUnauthorized());
    }

    private static ManagedAgent agent() {
        return new ManagedAgent(AGENT_ID,
                AgentDefinition.of("Scout", "cfg")
                        .withDescription("A test agent")
                        .withInstructions("prompt")
                        .withMaxRounds(5),
                Optional.empty(), Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE,
                Optional.empty(), Optional.empty(), 0);
    }

    /** Only finds the agent; everything else fails. */
    private static final class OneAgent implements AgentManagement {

        @Override
        public Optional<ManagedAgent> findAgentById(AgentId id) {
            return Optional.of(agent());
        }

        @Override public List<ManagedAgent> getAgents() { throw new UnsupportedOperationException(); }
        @Override public Optional<ManagedAgent> findAgentByName(String name) { throw new UnsupportedOperationException(); }
        @Override public ManagedAgent create(ManagedAgent agent) { throw new UnsupportedOperationException(); }
        @Override public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
            throw new UnsupportedOperationException();
        }
        @Override public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
            throw new UnsupportedOperationException();
        }
        @Override public ManagedAgent copy(AgentId id) { throw new UnsupportedOperationException(); }
        @Override public void delete(AgentId id) { throw new UnsupportedOperationException(); }
    }
}
