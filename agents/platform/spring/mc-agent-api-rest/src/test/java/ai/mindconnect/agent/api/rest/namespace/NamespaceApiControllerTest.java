package ai.mindconnect.agent.api.rest.namespace;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.scope.Namespace;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The caller's namespaces over REST: listed with the caller's role, selected and left by a member, and the
 * variables of one set by its admins without a value ever coming back.
 */
class NamespaceApiControllerTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new NamespaceApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aCallerSeesTheNamespacesTheyAreInWithTheirRole() throws Exception {
        api.actAs(ALICE);
        mvc.perform(get("/api/namespaces")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='acme')].role").value("user"))
                .andExpect(jsonPath("$.data[?(@.id=='acme')].name").value("Acme"))
                .andExpect(jsonPath("$.data[?(@.id=='acme')].members").value(3))
                .andExpect(jsonPath("$.data[?(@.id=='acme')].current").value(true));
        mvc.perform(get("/api/namespaces/{id}", "elsewhere")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));

        api.actAs(CAROL);
        mvc.perform(get("/api/namespaces/{id}", "acme")).andExpect(jsonPath("$.role").value("creator"));
    }

    @Test
    void aMemberSelectsANamespaceAndLeavesIt() throws Exception {
        api.actAs(ALICE);
        mvc.perform(post("/api/namespaces/{id}/select", "acme")).andExpect(status().isOk())
                .andExpect(jsonPath("$.selected").value(true));
        assertThat(api.runtime.userService().activeNamespace(ALICE)).contains(new Namespace("acme"));
        mvc.perform(post("/api/namespaces/{id}/select", "elsewhere")).andExpect(status().isNotFound());

        mvc.perform(post("/api/namespaces/{id}/leave", "acme")).andExpect(status().isNoContent());
        mvc.perform(get("/api/namespaces")).andExpect(jsonPath("$.data[?(@.id=='acme')]").isEmpty());
        assertThat(api.runtime.userService().activeNamespace(ALICE))
                .contains(api.runtime.namespaceService().defaultNamespace());
    }

    @Test
    void onlyAnAdminSetsAndListsTheVariablesOfANamespaceAndNoValueComesBack() throws Exception {
        api.actAs(ALICE);
        mvc.perform(get("/api/namespaces/{id}/variables", "acme")).andExpect(status().isForbidden());
        mvc.perform(put("/api/namespaces/{id}/variables/{name}", "acme", "TEAM_KEY")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"s3cret\"}"))
                .andExpect(status().is4xxClientError());

        api.actAs(CAROL);
        mvc.perform(put("/api/namespaces/{id}/variables/{name}", "acme", "TEAM_KEY")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"s3cret\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("TEAM_KEY"));
        mvc.perform(get("/api/namespaces/{id}/variables", "acme"))
                .andExpect(jsonPath("$.data[*].name", Matchers.contains("TEAM_KEY")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("s3cret"))));
        mvc.perform(delete("/api/namespaces/{id}/variables/{name}", "acme", "TEAM_KEY"))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/namespaces/{id}/variables/{name}", "acme", "TEAM_KEY"))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyItsCreatorDeletesANamespaceAndItIsGoneForEveryMember() throws Exception {
        api.actAs(ALICE);
        mvc.perform(delete("/api/namespaces/{id}", "acme")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(delete("/api/namespaces/{id}", "elsewhere")).andExpect(status().isNotFound());
        assertThat(api.runtime.namespaceService().findNamespace(new Namespace("acme"))).isPresent();
        mvc.perform(post("/api/namespaces/{id}/select", "acme")).andExpect(status().isOk());

        api.actAs(CAROL);
        mvc.perform(post("/api/namespaces/{id}/select", "acme")).andExpect(status().isOk());
        mvc.perform(delete("/api/namespaces/{id}", "acme")).andExpect(status().isNoContent());

        assertThat(api.runtime.namespaceService().findNamespace(new Namespace("acme"))).isEmpty();
        assertThat(api.runtime.userService().activeNamespace(CAROL))
                .contains(api.runtime.namespaceService().defaultNamespace());
        assertThat(api.runtime.userService().activeNamespace(ALICE))
                .contains(api.runtime.namespaceService().defaultNamespace());
        mvc.perform(delete("/api/namespaces/{id}", "acme")).andExpect(status().isNotFound());
    }

    @Test
    void whomTheInstallationDoesNotLetCreateNamespacesIsRefused() throws Exception {
        api.actAs(ALICE);

        mvc.perform(post("/api/namespaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"alices\",\"displayName\":\"Alice's\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(get("/api/namespaces/{id}", "alices")).andExpect(status().isNotFound());
    }
}
