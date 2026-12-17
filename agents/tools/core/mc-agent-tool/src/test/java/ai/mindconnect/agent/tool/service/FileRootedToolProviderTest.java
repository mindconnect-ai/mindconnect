package ai.mindconnect.agent.tool.service;

import java.util.List;
import java.util.Optional;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Where a file-rooted tool works: the session's working directory first —
 * it is where the user is — then the tool's own override, then the
 * runtime default, then home.
 */
class FileRootedToolProviderTest {

    private static final AgentId AGENT = AgentId.random();
    private static final ToolBinding PLAIN = ToolBinding.of("file_read");
    private static final ToolBinding PINNED = ToolBinding.of("file_read").withOverrides(Map.of("baseDir", "/pinned"));

    private static ToolCallScope scope(String workingDir) {
        return ToolCallScope.ofSession(UserId.of("u"), SessionId.random(), new ai.mindconnect.agent.loop.domain.SessionDirectories(Optional.ofNullable(workingDir).filter(directory -> !directory.isBlank()).map(java.nio.file.Path::of),
                java.util.List.of())).forAgent(AGENT);
    }

    @Test
    void theSessionsWorkingDirectoryWins() {
        assertThat(FileRootedToolProvider.roots(Optional.of(scope("/home/me/src/app")), PLAIN, "/default").base().toString()).isEqualTo("/home/me/src/app");
        assertThat(FileRootedToolProvider.roots(Optional.of(scope("/home/me/src/app")), PINNED, "/default").base().toString())
                .as("even over the tool's own override — the user chose the directory for this chat")
                .isEqualTo("/home/me/src/app");
    }

    @Test
    void theRootsCarryTheAdditionalDirectories() {
        ToolCallScope scope = ToolCallScope.ofSession(UserId.of("u"), SessionId.random(),
                new ai.mindconnect.agent.loop.domain.SessionDirectories(Optional.of(java.nio.file.Path.of("/home/me/src/app")),
                        java.util.List.of(java.nio.file.Path.of("/home/me/lib")))).forAgent(AGENT);

        var roots = FileRootedToolProvider.roots(Optional.of(scope), PINNED, "/default");
        assertThat(roots.base()).isEqualTo(java.nio.file.Path.of("/home/me/src/app"));
        assertThat(roots.extra()).containsExactly(java.nio.file.Path.of("/home/me/lib"));

        var fallback = FileRootedToolProvider.roots(Optional.of(scope(null)), PINNED, "/default");
        assertThat(fallback.base()).isEqualTo(java.nio.file.Path.of("/pinned"));
        assertThat(fallback.extra()).isEmpty();
        assertThat(FileRootedToolProvider.roots(Optional.empty(), PLAIN, "/default").base()).isEqualTo(java.nio.file.Path.of("/default"));
    }

    @Test
    void withoutOneTheOverrideThenTheDefaultThenHome() {
        assertThat(FileRootedToolProvider.roots(Optional.of(scope(null)), PINNED, "/default").base().toString()).isEqualTo("/pinned");
        assertThat(FileRootedToolProvider.roots(Optional.of(scope(null)), PLAIN, "/default").base().toString()).isEqualTo("/default");
        assertThat(FileRootedToolProvider.roots(Optional.of(scope("")), PLAIN, "").base().toString()).isEqualTo(System.getProperty("user.home"));
        assertThat(FileRootedToolProvider.roots(Optional.empty(), PLAIN, "/default").base().toString()).as("no scope at all").isEqualTo("/default");
    }
}
