package ai.mindconnect.agent.api.rest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.util.ServletRequestPathUtils;

import ai.mindconnect.agent.api.rest.ApiRestAutoConfiguration;
import ai.mindconnect.agent.scope.ScopeSupplier;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Which origins a browser may call the REST API from, as {@code mindconnect.cors.allowed-origins} says: unset, the
 * host's own only; {@code /api/version} every origin.
 */
class CrossOriginTest {

    @Test
    void unset_no_other_origin_may_call_the_api() throws Exception {
        MockHttpServletResponse response = call("", "/api/agents", "https://a.example");

        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    @Test
    void unset_every_origin_may_still_ask_the_version() throws Exception {
        MockHttpServletResponse response = call("", "/api/version", "vscode-webview://abc");

        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo("vscode-webview://abc");
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isNull();
    }

    @Test
    void the_origins_set_may_call_with_the_session_cookie_and_no_other() throws Exception {
        String origins = "https://a.example, https://b.example";

        MockHttpServletResponse named = call(origins, "/api/agents", "https://b.example");
        assertThat(named.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo("https://b.example");
        assertThat(named.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true");
        MockHttpServletResponse other = call(origins, "/api/agents", "https://c.example");
        assertThat(other.getStatus()).isEqualTo(403);
        assertThat(other.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    @Test
    void a_star_lets_every_origin_call_without_the_session_cookie() throws Exception {
        MockHttpServletResponse response = call("*", "/api/agents", "https://c.example");

        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo("https://c.example");
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isNull();
    }

    /** A cross-origin {@code GET} as Spring's CORS processing answers it with the configuration's mappings. */
    private static MockHttpServletResponse call(String allowedOrigins, String path, String origin) throws Exception {
        ExposedCorsRegistry registry = new ExposedCorsRegistry();
        new ApiRestAutoConfiguration(ScopeSupplier.local(), allowedOrigins,
                new DefaultListableBeanFactory().getBeanProvider(ObjectMapper.class)).addCorsMappings(registry);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.setCorsConfigurations(registry.configurations());

        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8080);
        request.addHeader(HttpHeaders.ORIGIN, origin);
        ServletRequestPathUtils.parseAndCache(request);
        MockHttpServletResponse response = new MockHttpServletResponse();
        new DefaultCorsProcessor().processRequest(source.getCorsConfiguration(request), request, response);
        return response;
    }

    private static final class ExposedCorsRegistry extends CorsRegistry {
        Map<String, CorsConfiguration> configurations() {
            return getCorsConfigurations();
        }
    }
}
