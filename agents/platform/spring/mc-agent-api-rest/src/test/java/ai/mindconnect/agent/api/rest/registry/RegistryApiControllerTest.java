package ai.mindconnect.agent.api.rest.registry;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiErrorAdvice;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.ImportedItem;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryIndex;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Registries over REST: a source is added and removed, what it offers is listed with where it stands here, and
 * an entry is installed through the registry service; an entry the index does not have is not asked for.
 */
class RegistryApiControllerTest {

    private static final RegistrySourceId TEAM = RegistrySourceId.of("team");
    private static final RegistryEntry REVIEWER = new RegistryEntry("reviewer", RegistryItemType.AGENT, "Reviewer",
            "Reviews code.", "1.0", "agents/reviewer.json", null, null, null, null);

    private final RegistryService registryService = mock(RegistryService.class);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final MockMvc mvc;

    RegistryApiControllerTest() {
        RegistrySource team = new RegistrySource(TEAM, "Team", "acme", "agents", null, null, "ACME_TOKEN", null, null,
                3L);
        when(registryService.sources()).thenReturn(List.of(team));
        when(registryService.findSource(TEAM)).thenReturn(Optional.of(team));
        when(registryService.findSource(RegistrySourceId.of("none"))).thenReturn(Optional.empty());
        when(registryService.saveSource(any())).thenAnswer(saved -> saved.getArgument(0));
        when(registryService.search(TEAM, "rev", RegistryItemType.AGENT)).thenReturn(List.of(REVIEWER));
        when(registryService.status(REVIEWER)).thenReturn(new RegistryService.EntryStatus(true, false));
        when(registryService.index(TEAM)).thenReturn(new RegistryIndex(1, "Team", null, List.of(REVIEWER), 0));
        when(registryService.importEntry(TEAM, "reviewer", ImportMode.OVERWRITE)).thenReturn(
                new ImportReport("team", "reviewer", List.of(ImportedItem.imported(REVIEWER, "Reviewer"))));
        when(registryService.removeEntry(TEAM, "reviewer", Set.of())).thenReturn(
                new ImportReport("team", "reviewer", List.of()));
        registry.provide(RegistryService.class, () -> registryService);
        mvc = MockMvcBuilders.standaloneSetup(new RegistryApiController(RegistryRuntime.over(registry)))
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice()).build();
    }

    @Test
    void aSourceIsListedReplacedKeepingItsVersionAndRemoved() throws Exception {
        mvc.perform(get("/api/registries")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("team"))
                .andExpect(jsonPath("$.data[0].ref").value("main"))
                .andExpect(jsonPath("$.data[0].tokenEnvVar").value("ACME_TOKEN"));

        mvc.perform(put("/api/registries/{id}", "team").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"owner\":\"acme\",\"repo\":\"agents\",\"ref\":\"next\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ref").value("next"));
        verify(registryService).saveSource(new RegistrySource(TEAM, null, "acme", "agents", "next", null, null,
                null, null, 3L));
        mvc.perform(put("/api/registries/{id}", "team").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repo\":\"agents\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(delete("/api/registries/{id}", "team")).andExpect(status().isNoContent());
        verify(registryService).deleteSource(TEAM);
        mvc.perform(delete("/api/registries/{id}", "none")).andExpect(status().isNotFound());
    }

    @Test
    void whatASourceOffersIsListedAndAnEntryInstalledAndRemoved() throws Exception {
        mvc.perform(get("/api/registries/{id}/entries", "team").param("q", "rev").param("type", "agent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].entry.id").value("reviewer"))
                .andExpect(jsonPath("$.data[0].installable").value(true))
                .andExpect(jsonPath("$.data[0].present").value(false));
        mvc.perform(get("/api/registries/{id}/entries", "team").param("type", "gadget"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/registries/{id}/entries/{entry}/install", "team", "reviewer")
                        .param("overwrite", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].name").value("Reviewer"))
                .andExpect(jsonPath("$.items[0].status").value("imported"));
        mvc.perform(delete("/api/registries/{id}/entries/{entry}", "team", "reviewer")).andExpect(status().isOk());

        mvc.perform(post("/api/registries/{id}/entries/{entry}/install", "team", "unknown"))
                .andExpect(status().isNotFound());
        verify(registryService, never()).importEntry(TEAM, "unknown", ImportMode.SKIP_EXISTING);
        mvc.perform(post("/api/registries/{id}/refresh", "team")).andExpect(status().isNoContent());
        verify(registryService).refresh(TEAM);
    }
}
