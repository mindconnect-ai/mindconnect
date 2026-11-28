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
import ai.mindconnect.agent.runtime.api.domain.Session;

/** Writes a text file in the session's working directory, replacing one that is there. */
public final class WriteFileTool implements Tool {

    private final HarnessDirectories directories;
    private final Session session;

    /** @param session the session whose working directory it works in */
    public WriteFileTool(HarnessDirectories directories, Session session) {
        this.directories = directories;
        this.session = session;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition("write_file",
                "Writes a text file in the project. An existing file of that name is replaced.",
                Map.of("type", "object",
                        "properties", Map.of(
                                "path", Map.of("type", "string",
                                        "description", "The file, relative to the project directory"),
                                "content", Map.of("type", "string", "description", "The whole content of the file")),
                        "required", List.of("path", "content")));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        String path = String.valueOf(call.arguments().get("path"));
        if (!(call.arguments().get("content") instanceof String content)) {
            return ToolOutput.failed("Error: write_file needs the content to write");
        }
        Path file = directories.workspaceFile(session, path);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
            return ToolOutput.ok("Wrote " + path + " (" + content.length() + " characters).");
        } catch (IOException e) {
            return ToolOutput.failed("Error: cannot write " + path + " — " + e.getMessage());
        }
    }
}
