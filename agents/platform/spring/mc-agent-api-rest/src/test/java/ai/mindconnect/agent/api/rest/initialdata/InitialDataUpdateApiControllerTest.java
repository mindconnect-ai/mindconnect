package ai.mindconnect.agent.api.rest.initialdata;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.EntityType;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.InitialDataUpdate;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService.Status;
import ai.mindconnect.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Initial data updates over REST: an admin reviews and applies what is pending, a record or a field of it; an
 * update that is not pending is not applied, and a member reaches none of it.
 */
class InitialDataUpdateApiControllerTest {

    @TempDir
    Path dir;

    private final InitialDataUpdateService updateService = mock(InitialDataUpdateService.class);
    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        when(updateService.pending()).thenReturn(List.of(new InitialDataUpdate(EntityType.AGENT, "reviewer",
                Status.CHANGED, List.of(new FieldChange("description", "\"Old\"", "\"New\"")))));
        when(updateService.applyAll()).thenReturn(1);
        api = new ApiRuntime(dir, Plugin.of("initial-data",
                registry -> registry.provide(InitialDataUpdateService.class, () -> updateService)));
        mvc = api.mvc(new InitialDataUpdateApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void anAdminReviewsAndAppliesWhatIsPending() throws Exception {
        api.actAs(CAROL);
        mvc.perform(get("/api/initial-data-updates")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("agent:reviewer"))
                .andExpect(jsonPath("$.data[0].type").value("agent"))
                .andExpect(jsonPath("$.data[0].status").value("CHANGED"))
                .andExpect(jsonPath("$.data[0].diffs[0].field").value("description"));

        mvc.perform(post("/api/initial-data-updates/apply").param("id", "agent:reviewer").param("field", "description"))
                .andExpect(status().isNoContent());
        verify(updateService).applyField("agent:reviewer", "description");
        mvc.perform(post("/api/initial-data-updates/apply").param("id", "agent:reviewer"))
                .andExpect(status().isNoContent());
        verify(updateService).apply("agent:reviewer");
        mvc.perform(post("/api/initial-data-updates/apply-all")).andExpect(jsonPath("$.applied").value(1));

        mvc.perform(post("/api/initial-data-updates/apply").param("id", "agent:unknown"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/initial-data-updates/apply").param("id", "agent:reviewer").param("field", "tools"))
                .andExpect(status().isNotFound());
        verify(updateService, never()).apply("agent:unknown");
        verify(updateService, never()).applyField("agent:reviewer", "tools");
    }

    @Test
    void aMemberReachesNoneOfIt() throws Exception {
        api.actAs(ALICE);
        mvc.perform(get("/api/initial-data-updates")).andExpect(status().isForbidden());
        mvc.perform(post("/api/initial-data-updates/apply").param("id", "agent:reviewer"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/initial-data-updates/apply-all")).andExpect(status().isForbidden());
        verifyNoInteractions(updateService);
    }
}
