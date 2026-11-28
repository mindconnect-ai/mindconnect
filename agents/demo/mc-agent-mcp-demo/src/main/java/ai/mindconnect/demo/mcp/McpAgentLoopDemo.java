package ai.mindconnect.demo.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.llm.LlmChatModelGateway;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.adapter.tool.AgentLoopPluginToolResolver;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.CompositeToolResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.agent.tools.mcp.McpToolResolver;
import ai.mindconnect.llm.gateway.LlmRuntime;

/**
 * An agent loop with our tool plugins and the tools of an MCP server in one
 * resolver: bash from the plugins, the reference filesystem server started on
 * this machine through {@code npx}, both working in a fresh temporary
 * directory. Closing the resolver closes both — the plugin registry and the
 * server's connection.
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

        try (LlmRuntime llm = OpenAi.llmRuntime();
             CompositeToolResolver tool = ToolResolver.firstOf(
                     AgentLoopPluginToolResolver.load(workspace, Map.of(), List.of("bash")::contains),
                     McpToolResolver.of(McpServer.process("fs",
                             "npx", "-y", "@modelcontextprotocol/server-filesystem", workspace.toString())))) {

            System.out.println("tools: " + tool.toolDefinition().stream().map(d -> d.name()).toList());
            AgentLoop loop = DefaultAgentLoop.of(LlmChatModelGateway.of(llm.chat(), OpenAi.CONFIG),
                    "You are a helpful assistant working in the directory " + workspace
                            + ". Use absolute paths with the fs tools.", tool);

            TurnOutcome outcome = loop.start(
                    TurnContext.of(new InMemoryTurnJournal(), Console::print),
                    TurnMessage.user(args.length > 0 ? String.join(" ", args) : DEFAULT_TASK));

            System.out.println("\n[" + outcome + "]");
        }
    }
}
