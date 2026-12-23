package ai.mindconnect.agent.api.rest.profile;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** The caller's profile over REST: who they are, their time zone, and variables whose values never come back. */
class ProfileApiControllerTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new ProfileApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void theProfileNamesTheCallerTheirNamespaceAndWhetherTheyManageIt() throws Exception {
        api.actAs(ALICE);
        mvc.perform(get("/api/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()))
                .andExpect(jsonPath("$.namespace").value("acme"))
                .andExpect(jsonPath("$.managesNamespace").value(false))
                .andExpect(jsonPath("$.effectiveTimeZone").isNotEmpty());

        api.actAs(CAROL);
        mvc.perform(get("/api/me")).andExpect(jsonPath("$.managesNamespace").value(true));
    }

    @Test
    void aTimeZoneIsSetByItsIdAndAnythingElseIsRefused() throws Exception {
        api.actAs(ALICE);

        mvc.perform(put("/api/me/time-zone").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"timeZone\":\"Europe/Zurich\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value("Europe/Zurich"))
                .andExpect(jsonPath("$.effectiveTimeZone").value("Europe/Zurich"));
        mvc.perform(put("/api/me/time-zone").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"timeZone\":\"Middle/Earth\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(put("/api/me/time-zone").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aVariableIsTheCallersAndItsValueNeverComesBack() throws Exception {
        api.actAs(ALICE);
        mvc.perform(put("/api/me/variables/{name}", "MY_KEY").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"s3cret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("MY_KEY"))
                .andExpect(content().string(Matchers.not(Matchers.containsString("s3cret"))));
        mvc.perform(get("/api/me/variables"))
                .andExpect(jsonPath("$.data[*].name", Matchers.contains("MY_KEY")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("s3cret"))));

        api.actAs(BOB);
        mvc.perform(get("/api/me/variables")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete("/api/me/variables/{name}", "MY_KEY")).andExpect(status().isNotFound());

        api.actAs(ALICE);
        mvc.perform(delete("/api/me/variables/{name}", "MY_KEY")).andExpect(status().isNoContent());
        mvc.perform(get("/api/me/variables")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(put("/api/me/variables/{name}", "not a name").contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"x\"}")).andExpect(status().isBadRequest());
    }
}
