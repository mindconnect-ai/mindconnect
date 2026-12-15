package ai.mindconnect.agent.api.rest.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.scope.Scope;

/**
 * Every refusal of the REST API is an {@code ApiError} with a code, whatever refused it: the runtime, Spring around
 * the controller, or a capability the application does not have — with every advice of the host registered, so the
 * global ones that answer the screens in plain text are seen to stand behind it.
 */
class ApiErrorBodyTest {

    @RestController
    static class Refusing {

        @GetMapping("/api/test/denied")
        String denied() {
            throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), AccessAction.WRITE,
                    AccessResource.Agent.of("payroll"));
        }

        @GetMapping("/api/test/missing")
        String missing() {
            throw new NoSuchElementException("There is no agent payroll");
        }

        @GetMapping("/api/test/unconfigured")
        String unconfigured() {
            throw new NotConfiguredException("Vector stores");
        }

        @GetMapping("/api/test/signed-out")
        String signedOut() {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        @GetMapping("/api/test/param")
        String param(@RequestParam int count) {
            return "x".repeat(count);
        }

        @PostMapping("/api/test/json")
        Map<String, Object> json(@RequestBody Map<String, Object> body) {
            return body;
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Refusing())
            .setControllerAdvice(new AccessDeniedAdvice(), new RequestRefusedAdvice(), new ApiErrorAdvice())
            .setMessageConverters(HostJson.converters()).build();

    @Test
    void a_refusal_of_the_access_policy_is_an_api_error_and_not_the_plain_text_of_the_screens() throws Exception {
        mvc.perform(get("/api/test/denied")).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN")).andExpect(jsonPath("$.error").isNotEmpty());
        mvc.perform(get("/api/test/missing")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.error").value("There is no agent payroll"));
    }

    @Test
    void what_the_application_lacks_is_503_and_no_caller_401() throws Exception {
        mvc.perform(get("/api/test/unconfigured")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("NOT_CONFIGURED"));
        mvc.perform(get("/api/test/signed-out")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void what_spring_refuses_around_the_controller_is_an_api_error_too() throws Exception {
        mvc.perform(get("/api/test/param")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
        mvc.perform(get("/api/test/param").param("count", "many")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
        mvc.perform(post("/api/test/json").contentType(MediaType.TEXT_PLAIN).content("Hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("INVALID"));
        mvc.perform(post("/api/test/json").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID"));
    }
}
