package ai.mindconnect.agent.api.rest.controller;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The agent endpoints over a stored agent: the flat shape, what a request changes, and how a refusal answers. */
class AgentApiControllerAgentTest {

    private final AgentManagement stored =
            new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private MockMvc mvc;
    private ManagedAgent scout;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        // The access policy as far as these tests need it: nobody may manage the agent named "locked".
        registry.provide(AgentManagement.class, () -> new GuardedByName(stored));
        mvc = MockMvcBuilders.standaloneSetup(new AgentApiController(new AgentService(registry)))
                .setControllerAdvice(new ApiErrorAdvice()).build();
        scout = stored.create(ManagedAgent.of(AgentDefinition.of("scout", "small")
                .withModelSettings(ModelSettings.of("small").withTemperature(0.2).withMaxOutputTokens(900)
                        .withReasoningEffort("high"))
                .withToolBindings(ToolBinding.of("bash").withNeedsApproval(true))));
    }

    private static String path(ManagedAgent agent) {
        return "/api/agents/" + agent.id().value();
    }

    @Test
    void anAgentIsAnsweredFlat_inTheShapeAnUpdateTakes() throws Exception {
        mvc.perform(get(path(scout)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scout.id().value()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.name").value("scout"))
                .andExpect(jsonPath("$.llmConfigName").value("small"))
                .andExpect(jsonPath("$.skills.mode").value("ALL"))
                .andExpect(jsonPath("$.callable").value(true))
                .andExpect(jsonPath("$.tools[0].name").value("bash"))
                .andExpect(jsonPath("$.tools[0].needsApproval").value(true))
                .andExpect(jsonPath("$.tools[0].id").isNotEmpty())
                .andExpect(jsonPath("$.definition").doesNotExist());
        mvc.perform(get("/api/agents")).andExpect(jsonPath("$[0].name").value("scout"));
    }

    @Test
    void anotherModelKeepsTheRestOfTheModelSettings() throws Exception {
        mvc.perform(put(path(scout)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"llmConfigName\":\"large\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.llmConfigName").value("large"));

        ModelSettings settings = stored.findAgentById(scout.id()).orElseThrow().definition().modelSettings();
        assertThat(settings).isEqualTo(ModelSettings.of("large").withTemperature(0.2).withMaxOutputTokens(900)
                .withReasoningEffort("high"));
    }

    @Test
    void theOldNameOfTheSubAgentsIsStillRead() throws Exception {
        mvc.perform(put(path(scout)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"callableAgents\":[\"helper\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subAgents[0]").value("helper"));
    }

    @Test
    void aValueNoAgentCouldRunWithIs400() throws Exception {
        mvc.perform(put(path(scout)).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void anAgentTheCallerMayNotManageIs403() throws Exception {
        ManagedAgent locked = stored.create(ManagedAgent.of(AgentDefinition.of("locked", "small")));

        mvc.perform(put(path(locked)).contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void aMissingAgentIs404_withAVersionOrWithout() throws Exception {
        String missing = "/api/agents/" + EntityId.randomValue();

        mvc.perform(get(missing)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(put(missing).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(put(missing).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(post(missing + "/copy")).andExpect(status().isNotFound());
        mvc.perform(delete(missing)).andExpect(status().isNotFound());
    }

    @Test
    void aNameAnotherAgentHasIs409() throws Exception {
        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"scout\",\"llmConfigName\":\"small\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NAME_TAKEN"));
    }

    @Test
    void aVersionThatIsNoLongerStoredIs409_withBothVersions() throws Exception {
        stored.update(scout.id(), agent -> agent.withDefinition(agent.definition().withDescription("Finds.")));

        mvc.perform(put(path(scout)).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"icon\":\"map\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"))
                .andExpect(jsonPath("$.expectedVersion").value(1))
                .andExpect(jsonPath("$.storedVersion").value(2));
    }

    @Test
    void theToolsAreReplacedAndAnsweredAsTheAgent() throws Exception {
        mvc.perform(put(path(scout) + "/tools").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"name\":\"grep\"},{\"name\":\"glob\",\"enabled\":false}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools.length()").value(1))
                .andExpect(jsonPath("$.tools[0].name").value("grep"))
                .andExpect(jsonPath("$.tools[0].id").isNotEmpty());
        mvc.perform(put(path(scout) + "/tools").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"name\":\"grep\"},{\"name\":\"grep\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
    }

    @Test
    void aCopyIsAnsweredAndADeleteIs204() throws Exception {
        mvc.perform(post(path(scout) + "/copy")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("scout-copy"))
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(delete(path(scout))).andExpect(status().isNoContent());
        assertThat(stored.findAgentById(scout.id())).isEmpty();
    }

    /** Refuses to change the agent named "locked", as an access policy refuses whom it does not let manage it. */
    private record GuardedByName(AgentManagement agents) implements AgentManagement {

        @Override
        public List<ManagedAgent> getAgents() {
            return agents.getAgents();
        }

        @Override
        public Optional<ManagedAgent> findAgentById(AgentId id) {
            return agents.findAgentById(id);
        }

        @Override
        public Optional<ManagedAgent> findAgentByName(String name) {
            return agents.findAgentByName(name);
        }

        @Override
        public ManagedAgent create(ManagedAgent agent) {
            return agents.create(agent);
        }

        @Override
        public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
            manage(id);
            return agents.update(id, expectedVersion, change);
        }

        @Override
        public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
            manage(id);
            return agents.update(id, change);
        }

        @Override
        public ManagedAgent copy(AgentId id) {
            return agents.copy(id);
        }

        @Override
        public void delete(AgentId id) {
            agents.delete(id);
        }

        private void manage(AgentId id) {
            agents.findAgentById(id).filter(agent -> agent.definition().name().equals("locked")).ifPresent(agent -> {
                throw new AccessDeniedException(null, AccessAction.MANAGE, AccessResource.Agent.of("locked"));
            });
        }
    }
}
