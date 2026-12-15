package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

/**
 * With the virtual environment on, the chat's Files dialog shows the session's workspace there, where the agent
 * wrote its file, and not a directory of this machine. The workspace provider stands in for the server.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        "mindconnect.virtual-env.client.url=http://127.0.0.1:9",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
@Import(SessionFilesInTheVirtualEnvironmentTest.Workspace.class)
class SessionFilesInTheVirtualEnvironmentTest {

    private static final Path WORKSPACE = temporaryDirectory("mc-virtual-env-workspace");

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        Path dir = temporaryDirectory("mc-virtual-env-files-test");
        registry.add("mindconnect.data.base-dir", dir::toString);
        registry.add("mindconnect.tools.base-dir", dir::toString);
    }

    @Autowired TestRestTemplate rest;
    @Autowired LocalManagementRuntime runtime;

    @Test
    void the_files_dialog_lists_the_file_the_agent_wrote_in_the_workspace() throws IOException {
        Files.writeString(WORKSPACE.resolve("made-in-the-workspace.txt"), "from the virtual environment");
        assertThat(runtime.find(WorkspaceProvider.class)).as("the runtime's workspace provider").isPresent();
        // With sign-in off every request runs as the dev user, whose session it has to be.
        UserId user = UserId.of("mc_user");
        var asUser = runtime.in(Scope.of(Namespace.DEFAULT, user));
        ManagedAgent agent = asUser.agentManagement().getAgents().stream().findFirst().orElseThrow();
        ManagedSession session = asUser.sessionManagement().createSession(agent.sessionSpec(user));

        ResponseEntity<String> files = rest.getForEntity("/admin/sessions/" + session.id().value() + "/files",
                String.class);

        assertThat(files.getStatusCode().is2xxSuccessful()).as(files.getBody()).isTrue();
        assertThat(files.getBody()).contains("made-in-the-workspace.txt");
    }

    private static Path temporaryDirectory(String prefix) {
        try {
            return Files.createTempDirectory(prefix).toRealPath();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The session's workspace on the virtual environment server: one directory here. */
    @TestConfiguration
    static class Workspace {

        @Bean
        WorkspaceProvider workspaceProvider() {
            return new WorkspaceProvider() {
                @Override
                public WorkspaceFiles files(ToolCallScope scope, ToolBinding tool) {
                    return new LocalWorkspaceFiles(FileRoots.basedOn(WORKSPACE));
                }

                @Override
                public Optional<CommandRunner> commands(ToolCallScope scope, ToolBinding tool) {
                    return Optional.empty();
                }
            };
        }
    }
}
