package ai.mindconnect.agent.tool.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.SessionId;

/** A tool's path overrides and its default directory stay inside the namespace's area. */
class ConfinedToolRegistryTest {

    @TempDir
    Path data;

    private final List<ToolBinding> bindings = new ArrayList<>();
    private final List<Optional<ToolCallScope>> scopes = new ArrayList<>();
    private final ToolRegistry recording = request -> {
        bindings.add(request.binding());
        scopes.add(request.caller());
        return Optional.empty();
    };

    private ToolPathConfinement acme() {
        return new ToolPathConfinement(() -> data.resolve("acme"));
    }

    @Test
    void an_override_outside_the_area_is_found_on_save() {
        ToolPathConfinement confinement = acme();

        assertThat(confinement.outside(ToolBinding.of("file_read").withOverrides(Map.of("baseDir", "/")))).containsExactly("baseDir");
        assertThat(confinement.outside(ToolBinding.of("file_read").withOverrides(Map.of("baseDir", data.resolve("acme/../other").toString()))))
                .as("no climbing out with ..").containsExactly("baseDir");
        assertThat(confinement.outside(ToolBinding.of("code_execute").withOverrides(Map.of("mountDir", "~")))).containsExactly("mountDir");
        assertThat(confinement.outside(ToolBinding.of("file_read").withOverrides(Map.of("baseDir", data.resolve("acme/docs").toString())))).isEmpty();
        assertThat(confinement.outside(ToolBinding.of("file_read").withOverrides(Map.of("baseDir", "")))).isEmpty();
    }

    @Test
    void a_stored_override_outside_the_area_is_left_out_at_run_time() {
        ToolRegistry confined = new ConfinedToolRegistry(recording, acme());

        confined.resolve(ToolRequest.of(ToolBinding.of("file_read").withOverrides(Map.of("baseDir", "/etc", "maxBytes", 10))));

        assertThat(bindings).singleElement().satisfies(binding ->
                assertThat(binding.overrides()).doesNotContainKey("baseDir").containsEntry("maxBytes", 10));
    }

    @Test
    void a_call_without_a_working_directory_works_in_the_namespaces_tools_directory() {
        ToolRegistry confined = new ConfinedToolRegistry(recording, acme());
        Path chat = data.resolve("acme/chat");

        confined.resolve(ToolRequest.of(ToolBinding.of("file_read")).withCaller(ToolCallScope.detached(UserId.of("alice"))));
        confined.resolve(ToolRequest.of(ToolBinding.of("file_read")).withCaller(ToolCallScope.ofSession(UserId.of("alice"), SessionId.random(), SessionDirectories.of(chat))));

        Path tools = data.resolve("acme").toAbsolutePath().normalize().resolve(ConfinedToolRegistry.TOOLS_DIRECTORY);
        assertThat(scopes.get(0)).get().extracting(scope -> scope.directories().workingDirectory()).isEqualTo(Optional.of(tools));
        assertThat(Files.isDirectory(tools)).isTrue();
        assertThat(scopes.get(1)).get().extracting(scope -> scope.directories().workingDirectory())
                .as("a chat's own directory is kept").isEqualTo(Optional.of(chat));
    }
}
