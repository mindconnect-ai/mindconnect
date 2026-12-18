package ai.mindconnect.agent.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

/** The version's own filter chain takes {@code GET /api/version} and nothing beside it. */
class ApiVersionMatcherTest {

    @ParameterizedTest
    @CsvSource({
            "GET,    /api/version,   true",
            "POST,   /api/version,   false",
            "PUT,    /api/version,   false",
            "DELETE, /api/version,   false",
            "HEAD,   /api/version,   false",
            "GET,    /api/version/,  false",
            "GET,    /api/version/x, false",
            "GET,    /api/versions,  false",
            "GET,    /api/agents,    false",
            "GET,    /version,       false"})
    void takes_the_one_request(String method, String path, boolean taken) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);

        assertThat(MindconnectSecurityAutoConfiguration.API_VERSION.matches(request)).isEqualTo(taken);
    }
}
