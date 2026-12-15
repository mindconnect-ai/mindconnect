package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.api.rest.auth.RequestCaller;
import ai.mindconnect.agent.scope.ScopeSupplier;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@code GET /api/version} answers with no scope bound and nobody signed in — the module's signed-in check lets
 * it through and nothing else of the module is asked — and answers the build version and the protocol, nothing
 * more.
 */
class ApiVersionControllerTest {

    private final ScopeSupplier unbound = () -> {
        throw new IllegalStateException("No scope is bound");
    };
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ApiVersionController())
            .addInterceptors(new RequestCaller.SignedIn(unbound))
            .build();

    @Test
    void answers_without_a_scope_and_without_a_caller_the_version_and_the_protocol() throws Exception {
        String body = mvc.perform(get(ApiVersionController.PATH))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> json = new ObjectMapper().readValue(body, new TypeReference<>() { });
        assertThat(json.keySet()).containsExactlyInAnyOrder("version", "api");
        assertThat(json.get("api")).isEqualTo(2);
        assertThat(json.get("version")).isInstanceOf(String.class);
    }

    @Test
    void the_version_is_the_one_maven_built_the_module_as() {
        assertThat(ApiVersion.current().version()).isNotEqualTo(ApiVersion.UNKNOWN).matches("\\d+\\.\\d+\\.\\d+.*");
        assertThat(ApiVersion.current().api()).isEqualTo(ApiVersion.API);
    }

    @Test
    void every_other_method_is_not_this_endpoint() throws Exception {
        for (var request : List.of(
                post(ApiVersionController.PATH),
                delete(ApiVersionController.PATH))) {
            mvc.perform(request).andExpect(status().isMethodNotAllowed());
        }
        mvc.perform(get(ApiVersionController.PATH + "/x")).andExpect(status().isNotFound());
    }
}
