package ai.mindconnect.agent.api.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.api.rest.controller.ApiVersion;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;

/** The API server works in a strict scope: a thread with no request's scope bound is refused, not served in a default namespace. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        "server.address=127.0.0.1"
})
class ServerScopeTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-api-scope-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    TestRestTemplate http;

    @Test
    void the_scope_is_strict() {
        ThreadBoundScopeSupplier scope = context.getBean(ThreadBoundScopeSupplier.class);
        assertThat(scope.home()).isEmpty();
        assertThat(context.getBean(PluginRegistry.class).get(ScopeSupplier.class)).isSameAs(scope);
    }

    @Test
    void the_version_answers_with_sign_in_off_and_reads_nothing_of_a_scope() throws Exception {
        ResponseEntity<String> response = http.getForEntity("/api/version", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new ObjectMapper().readTree(response.getBody())).isEqualTo(new ObjectMapper().createObjectNode()
                .put("version", ApiVersion.current().version()).put("api", 2));
    }
}
