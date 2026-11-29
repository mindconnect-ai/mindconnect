package ai.mindconnect.demo.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;

/**
 * An agent loop with our tool plugins and the tools of an MCP server: bash
 * from the plugins, the reference filesystem server started on this machine
 * through {@code npx}, both working in a fresh temporary directory. Closing
 * the loop closes both — the plugin registry and the server's connection.
 *
 * <p>Needs {@code npx} on the path; makes paid calls to OpenAI, the key comes
 * from the environment or the repository's {@code mc.env} ({@code OPENAI_API_KEY}).
 */
public final class McpAgentLoopDemo {

    private static final String DEFAULT_TASK = "Read todo.txt with the fs tools, write its first item to done.txt "
            + "with the fs tools, then show both files with their line counts using bash.";

    private McpAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("mcp-loop-demo").toRealPath();
        Files.writeString(workspace.resolve("todo.txt"), "water the plants\nanswer the mail\n");
        System.out.println("workspace: " + workspace);

        try (AgentLoop loop = new AgentLoopBuilder()
                .model(OpenAi.config())
                .instructions("You are a helpful assistant working in the directory " + workspace
                        + ". Use absolute paths with the fs tools.")
                .toolPlugin(workspace, Map.of(), List.of("bash")::contains)
                .mcpServer(McpServer.process("fs",
                        "npx", "-y", "@modelcontextprotocol/server-filesystem", workspace.toString()))
                .build()) {

            TurnOutcome outcome = loop.start(
                    TurnContext.of(new InMemoryTurnJournal(), Console::print),
                    TurnMessage.user(args.length > 0 ? String.join(" ", args) : DEFAULT_TASK));

            System.out.println("\n[" + outcome + "]");
        }
    }
}
