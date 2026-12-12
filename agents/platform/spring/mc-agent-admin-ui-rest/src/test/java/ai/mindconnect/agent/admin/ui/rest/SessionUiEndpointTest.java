package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.service.NoSessionManagement;
import ai.mindconnect.agent.admin.ui.session.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.session.SessionTraceBinding;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.admin.ui.session.SessionBinding;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What a session's dialogs cannot show is answered with 503 and the reason as the body. */
class SessionUiEndpointTest {

    @Test
    void tracesWithoutTracePersistenceAreUnavailable() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, NoSessionManagement::new);
        registry.provide(ObjectMapper.class, ObjectMapper::new);
        registry.start();
        var router = AdminUiEndpointConfig.refusals(new UiRouter()
                .add(SessionBinding.bind(new SessionUiService(registry, null, null)))
                .add(SessionTraceBinding.bind(new SessionTraceUiService(registry, Optional::empty, null, null))));
        MockMvc mvc = MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(router)).build();

        for (String path : new String[] {"", "/table", "/t1"}) {
            mvc.perform(get("/admin/sessions/s1/traces" + path))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                            .isEqualTo("LLM call trace persistence is not enabled"));
        }
    }
}
