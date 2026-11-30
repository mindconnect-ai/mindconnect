package ai.mindconnect.cli;

import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The CLI's application context starts with the dependencies the jar ships.
 * A class missing from the class path (a dependency excluded on the way) shows
 * only when the bean that needs it is made, which no unit test of a library
 * does; this starts the whole context, every auto-configuration included, and
 * seeds the bundled initial data into a temporary directory. The REPL is
 * replaced, so nothing reads the terminal and no model is called.
 */
@SpringBootTest(classes = AgentCliApplication.class)
class AgentCliApplicationStartTest {

    @TempDir
    static Path dataDir;

    @MockitoBean
    CliRunner cliRunner;

    @Autowired
    ApplicationContext context;

    @DynamicPropertySource
    static void dataUnderTemporaryDirectory(DynamicPropertyRegistry registry) {
        registry.add("mindconnect.data.base-dir", () -> dataDir.toString());
        registry.add("mindconnect.agent.storage-dir", () -> dataDir.resolve("agents").toString());
        registry.add("mindconnect.message.storage-dir", () -> dataDir.resolve("messages").toString());
        registry.add("mindconnect.memory.storage-dir", () -> dataDir.resolve("memory").toString());
        registry.add("mindconnect.workspace.base-dir", () -> dataDir.resolve("workspaces").toString());
        registry.add("mindconnect.tools.base-dir", () -> dataDir.toString());
    }

    @Test
    void the_context_starts_and_seeds_the_bundled_mcp_registrations() throws IOException {
        assertThat(context.getBean(McpServerRepository.class)).isNotNull();
        try (Stream<Path> files = Files.walk(dataDir)) {
            assertThat(files.map(file -> file.getFileName().toString())).contains("gmail.json");
        }
    }
}
