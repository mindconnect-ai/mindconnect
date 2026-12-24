package ai.mindconnect.agent.api.rest.extension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiErrorAdvice;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Extensions over REST: the list says whose decision stands, a decision goes to the extension service, and one
 * it rules out is the caller's mistake.
 */
class ExtensionApiControllerTest {

    private static final ExtensionId JIRA = ExtensionId.of("jira");

    private final ExtensionService extensionService = mock(ExtensionService.class);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final MockMvc mvc;

    ExtensionApiControllerTest() {
        ExtensionService.Status jira = new ExtensionService.Status(new Extension(new ExtensionManifest(JIRA, "Jira",
                "1.2", "Tickets.", null, null, null, false, null, null), "classpath"), true, Optional.empty());
        when(extensionService.list()).thenReturn(List.of(jira));
        when(extensionService.find(JIRA)).thenReturn(Optional.of(jira));
        when(extensionService.find(ExtensionId.of("none"))).thenReturn(Optional.empty());
        registry.provide(ExtensionService.class, () -> extensionService);
        mvc = MockMvcBuilders.standaloneSetup(new ExtensionApiController(RegistryRuntime.over(registry)))
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice()).build();
    }

    @Test
    void theListSaysWhereAnExtensionStands() throws Exception {
        mvc.perform(get("/api/extensions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("jira"))
                .andExpect(jsonPath("$.data[0].name").value("Jira"))
                .andExpect(jsonPath("$.data[0].enabled").value(true))
                .andExpect(jsonPath("$.data[0].enabledByDefault").value(false))
                .andExpect(jsonPath("$.data[0].origin").value("default"))
                .andExpect(jsonPath("$.data[0].canDecideHere").value(true));
        mvc.perform(get("/api/extensions/{id}", "none")).andExpect(status().isNotFound());
    }

    @Test
    void aDecisionGoesToTheExtensionServiceAndOneItRulesOutIsInvalid() throws Exception {
        mvc.perform(put("/api/extensions/{id}/activation", "jira").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value("jira"));
        verify(extensionService).disable(JIRA, null);
        mvc.perform(delete("/api/extensions/{id}/activation", "jira")).andExpect(status().isOk());
        verify(extensionService).reset(JIRA);
        mvc.perform(put("/api/extensions/{id}/brand-activation", "jira").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"locked\":true}"))
                .andExpect(status().isOk());
        verify(extensionService).decideForBrand(JIRA, true, true, null);

        doThrow(new IllegalStateException("The operator switched 'jira' off")).when(extensionService)
                .enable(any(), any());
        mvc.perform(put("/api/extensions/{id}/activation", "jira").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The operator switched 'jira' off"));
        mvc.perform(put("/api/extensions/{id}/activation", "none").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isNotFound());
    }
}
