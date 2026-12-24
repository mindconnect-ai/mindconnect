package ai.mindconnect.agent.api.rest.llm;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.plugin.Plugin;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Listing the models of a provider that is still being filled in makes the server call a URL the caller names:
 * a member of the namespace may not, whoever sets up its configs may.
 */
class LlmModelApiAccessTest {

    private static final String UNLISTED = "{\"provider\":\"lm-studio\",\"baseUrl\":\"http://localhost:9\"}";

    @TempDir
    Path dir;

    @Test
    void onlyWhoManagesTheNamespaceAsksAProviderThatIsNotStored() throws Exception {
        try (ApiRuntime api = new ApiRuntime(dir, Plugin.of("llm", registry -> {
            registry.provide(LlmConfigService.class, () -> mock(LlmConfigService.class));
            registry.provide(SecretResolver.class, () -> config -> config);
        }))) {
            MockMvc mvc = api.mvc(new LlmModelApiController(api.runtime,
                    new StaticListableBeanFactory().getBeanProvider(OkHttpClient.class), HostJson.MAPPER));

            api.actAs(ALICE);
            mvc.perform(post("/api/llm-configs/models").contentType(MediaType.APPLICATION_JSON).content(UNLISTED))
                    .andExpect(status().isForbidden());

            api.actAs(CAROL);
            mvc.perform(post("/api/llm-configs/models").contentType(MediaType.APPLICATION_JSON).content(UNLISTED))
                    .andExpect(status().isOk());
        }
    }
}
