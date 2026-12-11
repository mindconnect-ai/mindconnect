package ai.mindconnect.agent.browsertest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.admin.AdminUiApplication;

/**
 * The admin UI app as it ships, started once for every smoke test on a random port, its data in a
 * directory of its own and the scripted model as its only LLM config: each test drives it over HTTP and
 * Server-Sent Events alone and asserts what a client sees. Every smoke test class extends this one and
 * adds no configuration, so they all share the one running application.
 */
@SpringBootTest(classes = AdminUiApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
                "mindconnect.auth.enabled=false",
                // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
                "server.address=127.0.0.1",
                "mindconnect.persistence=file",
                "mindconnect.namespace=local",
                "mindconnect.llm.scripted.enabled=true",
                "mindconnect.llm.configs.scripted.provider=scripted",
                "mindconnect.llm.configs.scripted.model=scripted",
                "mindconnect.llm.default-config=scripted",
                "logging.file.name=target/smoke-tests.log",
                // A session's stream is open until its client goes: waiting for it would only delay the end.
                "server.shutdown=immediate"})
@Import(SmokeTools.class)
@Timeout(60)
abstract class RunningApplication {

    @LocalServerPort
    int port;

    ApiClient api;

    @DynamicPropertySource
    static void dataDirectory(DynamicPropertyRegistry registry) {
        try {
            Path dir = Files.createTempDirectory("mc-smoke");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
            registry.add("mindconnect.tools.working-dir-root", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @BeforeEach
    void client() {
        api = new ApiClient(port);
    }
}
