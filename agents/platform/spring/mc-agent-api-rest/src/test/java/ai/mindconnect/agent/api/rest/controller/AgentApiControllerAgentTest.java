package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.EntityId;
import ai.mindconnect.agent.api.rest.service.SessionTurns;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The agent endpoints over a stored agent: what a request changes, and what it leaves. */
class AgentApiControllerAgentTest {

    private final AgentManagement agents =
            new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> agents);
        registry.provide(SessionManagement.class, () -> mock(SessionManagement.class));
        ObjectMapper json = org.springframework.http.converter.json.Jackson2ObjectMapperBuilder.json()
                .modulesToInstall(new IdJsonModule()).build();
        AgentApiController controller = new AgentApiController(WorkingDirPolicy.unrestricted(),
                mock(SessionTurns.class), mock(TurnFrameStream.class), registry, mock(MemoryCompaction.class),
                mock(ChatOpening.class), mock(FileStore.class), mock(SessionAccess.class), json, null);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
    }

    @Test
    void anotherModelKeepsTheRestOfTheModelSettings() throws Exception {
        ManagedAgent stored = agents.create(ManagedAgent.of(AgentDefinition.of("scout", "small")
                .withModelSettings(ModelSettings.of("small").withTemperature(0.2).withMaxOutputTokens(900)
                        .withReasoningEffort("high"))));

        mvc.perform(put("/api/agents/" + stored.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"llmConfigName\":\"large\"}"))
                .andExpect(status().isOk());

        ModelSettings settings = agents.findAgentById(AgentId.of(stored.id().value())).orElseThrow()
                .definition().modelSettings();
        assertThat(settings.model()).isEqualTo("large");
        assertThat(settings.temperature()).isEqualTo(0.2);
        assertThat(settings.maxOutputTokens()).isEqualTo(900);
        assertThat(settings.reasoningEffort()).isEqualTo("high");
    }

    @Test
    void aMissingAgentIsNotFound_withAVersionOrWithout() throws Exception {
        mvc.perform(put("/api/agents/" + EntityId.randomValue()).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/agents/" + EntityId.randomValue()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }
}
