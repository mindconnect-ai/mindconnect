package ai.mindconnect.agent.api.rest.notification;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationLevel;
import ai.mindconnect.user.port.in.NotificationService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;

/** The caller's notifications over REST: listed without being read, marked read, dismissed, and nobody else's. */
class NotificationApiControllerTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new NotificationApiController(api.runtime));
        api.runtime.scopeSupplier().callIn(Scope.of(ACME, ALICE), () -> api.runtime.get(NotificationService.class)
                .raiseAll(ALICE, List.of(
                        new Notification.Draft("key-1", NotificationLevel.INFO, "First", "One.", null, null),
                        new Notification.Draft("key-2", NotificationLevel.INFO, "Second", "Two.", "Open", "/x"))));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void theCallersNotificationsAreListedReadAndDismissed() throws Exception {
        api.actAs(ALICE);
        String listed = mvc.perform(get("/api/notifications")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.unreadCount").value(2))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/notifications")).andExpect(jsonPath("$.unreadCount").value(2));

        mvc.perform(post("/api/notifications/read")).andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0)).andExpect(jsonPath("$.data.length()").value(2));

        String first = JsonPath.read(listed, "$.data[0].id");
        mvc.perform(delete("/api/notifications/{id}", first)).andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications")).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(delete("/api/notifications")).andExpect(jsonPath("$.dismissed").value(1));
        mvc.perform(get("/api/notifications")).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void anotherUserSeesAndDismissesNoneOfThem() throws Exception {
        api.actAs(ALICE);
        String alices = JsonPath.read(mvc.perform(get("/api/notifications")).andReturn().getResponse()
                .getContentAsString(), "$.data[0].id");

        api.actAs(BOB);
        mvc.perform(get("/api/notifications")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete("/api/notifications/{id}", alices)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/notifications")).andExpect(jsonPath("$.dismissed").value(0));

        api.actAs(ALICE);
        mvc.perform(get("/api/notifications")).andExpect(jsonPath("$.data.length()").value(2));
    }
}
