package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.service.RegistryRuntime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.agent.AgentEditingService;
import ai.mindconnect.agent.management.agent.DefaultAgentEditingService;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The agent endpoints over a stored agent: the runtime's shape, what a merge patch changes, and how a refusal
 * answers.
 */
class AgentApiControllerAgentTest {

    /** The host's mapper as the JacksonPlugin builds it. */
    static final ObjectMapper JSON = new JsonMapperFactory(List.of()).builder().addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    private final AgentManagement stored =
            new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private MockMvc mvc;
    private ManagedAgent scout;

    private final PluginRegistry registry = new DefaultPluginRegistry();

    @BeforeEach
    void setUp() {
        // The access policy as far as these tests need it: nobody may manage the agent named "locked".
        registry.provide(AgentManagement.class, () -> new GuardedByName(stored));
        registry.provide(AgentEditingService.class, () -> new DefaultAgentEditingService(registry));
        mvc = MockMvcBuilders.standaloneSetup(new AgentApiController(
                RegistryRuntime.over(registry), JSON))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(WireJson.of(JSON)))
                .setControllerAdvice(new ApiErrorAdvice()).build();
        scout = stored.create(ManagedAgent.of(AgentDefinition.of("scout", "small")
                .withModelSettings(ModelSettings.of("small").withTemperature(0.2).withMaxOutputTokens(900)
                        .withReasoningEffort("high"))
                .withToolBindings(ToolBinding.of("bash").withNeedsApproval(true))
                .withMetadata("memory", Map.of("strategy", "window", "maxMessages", 20))
                .withMetadata("reviewers", List.of("critic"))));
    }

    private static String path(ManagedAgent agent) {
        return "/api/agents/" + agent.id().value();
    }

    private ResultActions patch(ManagedAgent agent, String body) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.patch(path(agent))
                .contentType(MediaType.parseMediaType("application/merge-patch+json")).content(body));
    }

    private ManagedAgent storedScout() {
        return stored.findAgentById(scout.id()).orElseThrow();
    }

    @Test
    void anAgentIsAnsweredInTheRuntimesShape_withoutTheIdItsDefinitionCarries() throws Exception {
        mvc.perform(get(path(scout)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scout.id().value()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.definition.name").value("scout"))
                .andExpect(jsonPath("$.definition.modelSettings.model").value("small"))
                .andExpect(jsonPath("$.definition.maxRounds").value(20))
                .andExpect(jsonPath("$.definition.tools[0].name").value("bash"))
                .andExpect(jsonPath("$.definition.tools[0].metadata.needsApproval").value(true))
                .andExpect(jsonPath("$.definition.metadata.memory.strategy").value("window"))
                .andExpect(jsonPath("$.definition.metadata.id").doesNotExist())
                .andExpect(jsonPath("$.name").doesNotExist())
                .andExpect(jsonPath("$.llmConfigName").doesNotExist());
        mvc.perform(get("/api/agents")).andExpect(jsonPath("$.data[0].definition.name").value("scout"));
    }

    @Test
    void anEnumValueIsReadAsTheApiWritesIt_inLowerCaseAlone() throws Exception {
        patch(scout, "{\"status\": \"deprecated\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("deprecated"));
        patch(scout, "{\"status\": \"ACTIVE\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("[draft, active, deprecated]")));
    }

    @Test
    void anAgentAsReadReadsBack() throws Exception {
        String read = mvc.perform(get(path(scout))).andReturn().getResponse().getContentAsString();

        assertThat(WireJson.of(JSON).readValue(read, ManagedAgent.class).definition().modelSettings())
                .isEqualTo(scout.definition().modelSettings());
    }

    @Test
    void aPatchSetsWhatItNames_atEveryDepth_andKeepsTheRest() throws Exception {
        patch(scout, "{\"definition\": {\"modelSettings\": {\"model\": \"large\"},"
                + " \"metadata\": {\"memory\": {\"maxMessages\": 40}}}, \"icon\": \"map\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.modelSettings.model").value("large"))
                .andExpect(jsonPath("$.version").value(2));

        ManagedAgent changed = storedScout();
        assertThat(changed.definition().modelSettings()).isEqualTo(ModelSettings.of("large").withTemperature(0.2)
                .withMaxOutputTokens(900).withReasoningEffort("high"));
        assertThat(changed.definition().metadata()).containsEntry("memory", Map.of("strategy", "window", "maxMessages", 40))
                .containsEntry("reviewers", List.of("critic"));
        assertThat(changed.definition().tools()).extracting(ToolBinding::name).containsExactly("bash");
        assertThat(changed.icon()).contains("map");
    }

    @Test
    void nullClears_andAnArrayIsReplacedWhole() throws Exception {
        patch(scout, "{\"icon\": \"map\"}");

        patch(scout, "{\"icon\": null, \"definition\": {\"modelSettings\": {\"temperature\": null},"
                + " \"metadata\": {\"reviewers\": null}, \"tools\": [{\"name\": \"grep\"}]}}")
                .andExpect(status().isOk());

        ManagedAgent changed = storedScout();
        assertThat(changed.icon()).isEmpty();
        assertThat(changed.definition().modelSettings().temperature()).isNull();
        assertThat(changed.definition().modelSettings().maxOutputTokens()).isEqualTo(900);
        assertThat(changed.definition().metadata()).doesNotContainKey("reviewers").containsKey("memory");
        assertThat(changed.definition().tools()).extracting(ToolBinding::name).containsExactly("grep");
        patch(scout, "{\"definition\": {\"tools\": null}}").andExpect(status().isOk());
        assertThat(storedScout().definition().tools()).isEmpty();
    }

    @Test
    void whatTheStoreOwnsIsIgnoredInAPatch() throws Exception {
        patch(scout, "{\"id\": \"other\", \"createdAt\": \"2020-01-01T00:00:00Z\","
                + " \"definition\": {\"metadata\": {\"id\": \"forged\"}}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scout.id().value()))
                .andExpect(jsonPath("$.definition.metadata.id").doesNotExist());

        ManagedAgent changed = storedScout();
        assertThat(changed.createdAt()).isEqualTo(scout.createdAt());
        assertThat(changed.definition().metadata()).containsEntry("id", scout.id().value());
    }

    @Test
    void aFieldTheAgentDoesNotHaveIs400_atAnyDepth() throws Exception {
        patch(scout, "{\"definition\": {\"systemPrompt\": \"x\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.error").value("ManagedAgent has no field 'definition.systemPrompt'"));
        patch(scout, "{\"llmConfigName\": \"large\"}").andExpect(status().isBadRequest());
        patch(scout, "{\"definition\": {\"maxRounds\": \"many\"}}").andExpect(status().isBadRequest());
        assertThat(storedScout()).isEqualTo(scout);
    }

    @Test
    void aValueNoAgentCouldRunWithIs400() throws Exception {
        patch(scout, "{\"definition\": {\"name\": \"\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.error").isNotEmpty());
        patch(scout, "{\"definition\": {\"maxRounds\": 0}}").andExpect(status().isBadRequest());
        patch(scout, "{\"definition\": {\"tools\": [{\"name\": \"grep\"}, {\"name\": \"grep\"}]}}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void anAgentIsCreatedInTheSameShape_whatTheStoreOwnsIgnored() throws Exception {
        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\": \"mine\", \"version\": 9, \"definition\": {\"name\": \"poet\","
                                + " \"modelSettings\": {\"model\": \"small\"}, \"maxRounds\": 5,"
                                + " \"metadata\": {\"callable\": false}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.not("mine")))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.definition.tools").isEmpty())
                .andExpect(jsonPath("$.definition.metadata.callable").value(false));
        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definition\": {\"name\": \"poet2\", \"maxRounds\": 5}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith(
                        "definition.modelSettings.model is needed")));
        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definition\": {\"modelSettings\": {\"model\": \"small\"}}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"));
    }

    @Test
    void aNewAgentNamingOnlyItsNameRunsOnTheDefaultModelWithTheDefaultRounds() throws Exception {
        registry.provide(DefaultModel.class, () -> new DefaultModel("house"));

        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definition\": {\"name\": \"poet\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.definition.modelSettings.model").value("house"))
                .andExpect(jsonPath("$.definition.maxRounds").value(AgentDefinition.DEFAULT_MAX_ROUNDS))
                .andExpect(jsonPath("$.definition.tools").isEmpty());
        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definition\": {\"name\": \"poet2\", \"modelSettings\": {\"model\": \"small\","
                                + " \"temperature\": 0.5}, \"maxRounds\": 3}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.modelSettings.model").value("small"))
                .andExpect(jsonPath("$.definition.modelSettings.temperature").value(0.5))
                .andExpect(jsonPath("$.definition.maxRounds").value(3));
    }

    @Test
    void anAgentTheCallerMayNotManageIs403() throws Exception {
        ManagedAgent locked = stored.create(ManagedAgent.of(AgentDefinition.of("locked", "small")));

        patch(locked, "{\"definition\": {\"description\": \"x\"}}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
    }

    @Test
    void aMissingAgentIs404_withAVersionOrWithout() throws Exception {
        String missing = "/api/agents/" + EntityId.randomValue();

        mvc.perform(get(missing)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("not_found"));
        mvc.perform(MockMvcRequestBuilders.patch(missing).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(MockMvcRequestBuilders.patch(missing).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(post(missing + "/copy")).andExpect(status().isNotFound());
        mvc.perform(delete(missing)).andExpect(status().isNotFound());
    }

    @Test
    void aNameAnotherAgentHasIs409() throws Exception {
        mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definition\": {\"name\": \"scout\", \"modelSettings\": {\"model\": \"small\"},"
                                + " \"maxRounds\": 5}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("name_taken"));
    }

    @Test
    void aVersionThatIsNoLongerStoredIs409_withBothVersions() throws Exception {
        stored.update(scout.id(), agent -> agent.withDefinition(agent.definition().withDescription("Finds.")));

        patch(scout, "{\"version\":1,\"icon\":\"map\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("stale_version"))
                .andExpect(jsonPath("$.expectedVersion").value(1))
                .andExpect(jsonPath("$.storedVersion").value(2));
        patch(scout, "{\"version\":2,\"icon\":\"map\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3));
    }

    @Test
    void aCopyIsAnsweredAndADeleteIs204() throws Exception {
        mvc.perform(post(path(scout) + "/copy")).andExpect(status().isOk())
                .andExpect(jsonPath("$.definition.name").value("scout-copy"))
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
