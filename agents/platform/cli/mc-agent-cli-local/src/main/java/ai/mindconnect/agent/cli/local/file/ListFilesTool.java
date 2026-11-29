package ai.mindconnect.agent.cli.local.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.api.domain.Session;

/** Lists the files of the session's working directory, the harness' own folder left out. */
public final class ListFilesTool implements Tool {

    private static final int MOST_FILES = 200;

    private final HarnessDirectories directories;
    private final Session session;

    /** @param session the session whose working directory it works in */
    public ListFilesTool(HarnessDirectories directories, Session session) {
        this.directories = directories;
        this.session = session;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition("list_files", "Lists the files of the project, with their paths.",
                Map.of("type", "object", "properties", Map.of()));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        Path workspace = directories.workspaceFile(session, "");
        try (Stream<Path> files = Files.walk(workspace)) {
            String listing = files.filter(Files::isRegularFile)
                    .filter(file -> !HarnessDirectories.isConfigFile(workspace, file))
                    .map(file -> workspace.relativize(file).toString())
                    .sorted()
                    .limit(MOST_FILES)
                    .collect(Collectors.joining("\n"));
            return ToolOutput.ok(listing.isEmpty() ? "The project has no files." : listing);
        } catch (IOException e) {
            return ToolOutput.failed("Error: cannot list the project — " + e.getMessage());
        }
    }
}
