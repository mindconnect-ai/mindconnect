package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class ApiErrorResolverTest {

    private final ApiErrorResolver resolver = new ApiErrorResolver();

    @Test
    void an_address_no_endpoint_has_is_a_not_found_of_the_api() throws Exception {
        MockHttpServletResponse response = resolve("GET", "/api/x", new NoResourceFoundException(HttpMethod.GET, "api/x"));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"No endpoint GET /api/x\",\"code\":\"not_found\"}");
    }

    @Test
    void a_method_or_media_type_an_endpoint_does_not_take_keeps_its_status_and_is_invalid() throws Exception {
        MockHttpServletResponse method = resolve("PUT", "/ns/acme/api/sessions",
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")));
        MockHttpServletResponse accept = resolve("GET", "/api/sessions",
                new HttpMediaTypeNotAcceptableException("text/csv"));

        assertThat(method.getStatus()).isEqualTo(405);
        assertThat(method.getContentAsString()).contains("\"code\":\"invalid\"").contains("PUT");
        assertThat(accept.getStatus()).isEqualTo(406);
        assertThat(accept.getContentAsString()).contains("\"code\":\"invalid\"");
    }

    @Test
    void a_failure_of_the_server_is_failed_without_its_cause() throws Exception {
        MockHttpServletResponse response = resolve("GET", "/api/sessions",
                new IllegalStateException("password=hunter2 at db.internal"));

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).contains("\"code\":\"failed\"").doesNotContain("hunter2");
    }

    @Test
    void another_address_is_left_to_the_host() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/admin/x");

        assertThat(resolver.resolveException(request, new MockHttpServletResponse(), null,
                new IllegalStateException("broken"))).isNull();
    }

    private MockHttpServletResponse resolve(String method, String path, Exception failure) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThat(resolver.resolveException(new MockHttpServletRequest(method, path), response, null, failure)).isNotNull();
        return response;
    }
}
