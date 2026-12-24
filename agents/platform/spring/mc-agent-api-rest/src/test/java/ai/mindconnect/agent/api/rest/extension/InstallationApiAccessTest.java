package ai.mindconnect.agent.api.rest.extension;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.api.rest.registry.RegistryApiController;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * What a namespace installs is its admin's business: a member reaches neither the registries nor the extensions,
 * and the services behind them, which ask nobody who calls, are not asked at all.
 */
class InstallationApiAccessTest {

    @TempDir
    Path dir;

    private final RegistryService registryService = mock(RegistryService.class);
    private final ExtensionService extensionService = mock(ExtensionService.class);
    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiRuntime(dir, Plugin.of("installation", registry -> {
            registry.provide(RegistryService.class, () -> registryService);
            registry.provide(ExtensionService.class, () -> extensionService);
        }));
        mvc = api.mvc(new RegistryApiController(api.runtime), new ExtensionApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aMemberReachesNeitherRegistriesNorExtensions() throws Exception {
        api.actAs(ALICE);
        mvc.perform(get("/api/registries")).andExpect(status().isForbidden());
        mvc.perform(put("/api/registries/{id}", "team").contentType(MediaType.APPLICATION_JSON)
                .content("{\"owner\":\"acme\",\"repo\":\"agents\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/registries/{id}", "team")).andExpect(status().isForbidden());
        mvc.perform(post("/api/registries/{id}/entries/{entry}/install", "team", "reviewer"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/extensions")).andExpect(status().isForbidden());
        mvc.perform(put("/api/extensions/{id}/activation", "jira").contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/extensions/{id}/brand-activation", "jira").contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false,\"locked\":true}")).andExpect(status().isForbidden());
        verifyNoInteractions(registryService, extensionService);
    }

    @Test
    void anAdminReachesBoth() throws Exception {
        api.actAs(CAROL);
        mvc.perform(get("/api/registries")).andExpect(status().isOk());
        mvc.perform(get("/api/extensions")).andExpect(status().isOk());
    }
}
