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
 * The same loop with a remote MCP server: DeepWiki, which answers questions
 * about public GitHub repositories over streamable HTTP and needs no account,
 * beside bash from our plugins. A server that wants a token gets it with
 * {@code McpServer.http(id, url).withHeader("Authorization", "Bearer " + token)}.
 *
 * <p>Makes paid calls to OpenAI, the key comes from the environment or the
 * repository's {@code mc.env} ({@code OPENAI_API_KEY}).
 */
public final class RemoteMcpAgentLoopDemo {

    private static final String DEFAULT_TASK = "Ask DeepWiki which transports the repository "
            + "modelcontextprotocol/java-sdk supports, write a two-line answer to transports.md, "
            + "then show the file with bash.";

    private RemoteMcpAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("remote-mcp-demo").toRealPath();
        System.out.println("workspace: " + workspace);

        try (LlmRuntime llm = OpenAi.llmRuntime();
             CompositeToolResolver tool = ToolResolver.firstOf(
                     AgentLoopPluginToolResolver.load(workspace, Map.of(), List.of("bash")::contains),
                     McpToolResolver.of(McpServer.http("deepwiki", "https://mcp.deepwiki.com/mcp")))) {

            System.out.println("tools: " + tool.toolDefinition().stream().map(d -> d.name()).toList());
            AgentLoop loop = DefaultAgentLoop.of(LlmChatModelGateway.of(llm.chat(), OpenAi.CONFIG),
                    "You are a helpful assistant working in the directory " + workspace + ".", tool);

            TurnOutcome outcome = loop.start(
                    TurnContext.of(new InMemoryTurnJournal(), Console::print),
                    TurnMessage.user(args.length > 0 ? String.join(" ", args) : DEFAULT_TASK));

            System.out.println("\n[" + outcome + "]");
        }
    }
}
