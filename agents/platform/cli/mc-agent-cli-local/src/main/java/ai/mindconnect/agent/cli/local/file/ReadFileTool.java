package ai.mindconnect.agent.cli.local.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.api.domain.Session;

/** Reads a text file of the session's working directory. */
public final class ReadFileTool implements Tool {

    private final HarnessDirectories directories;
    private final Session session;

    /** @param session the session whose working directory it works in */
    public ReadFileTool(HarnessDirectories directories, Session session) {
        this.directories = directories;
        this.session = session;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition("read_file", "Reads a text file of the project and returns its content.",
                Map.of("type", "object",
                        "properties", Map.of("path", Map.of("type", "string",
                                "description", "The file, relative to the project directory")),
                        "required", List.of("path")));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        String path = String.valueOf(call.arguments().get("path"));
        Path file = directories.workspaceFile(session, path);
        if (!Files.isRegularFile(file)) {
            return ToolOutput.failed("Error: there is no file " + path);
        }
        try {
            return ToolOutput.ok(Files.readString(file));
        } catch (IOException e) {
            return ToolOutput.failed("Error: cannot read " + path + " — " + e.getMessage());
        }
    }
}
