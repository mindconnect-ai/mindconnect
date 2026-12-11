package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.service.NoSessionManagement;
import ai.mindconnect.agent.admin.ui.service.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.service.SessionUiService;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What a session's dialogs cannot show is answered with 503 and the reason as the body. */
class SessionUiControllerTest {

    @Test
    void tracesWithoutTracePersistenceAreUnavailable() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, NoSessionManagement::new);
        registry.provide(ObjectMapper.class, ObjectMapper::new);
        registry.start();
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SessionUiController(
                        new SessionUiService(registry, null, null), new SessionTraceUiService(registry, Optional::empty, null, null)))
                .setControllerAdvice(new UiServiceAdvice())
                .build();

        mvc.perform(get("/admin/api/sessions/s1/traces"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .isEqualTo("LLM call trace persistence is not enabled"));
    }
}
