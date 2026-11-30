package ai.mindconnect.demo.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent loop with the tools of a local MCP server: the reference filesystem server, started on this
 * machine through {@code npx} over a fresh temporary directory. Its tools are named after the id given
 * ({@code fs_read_text_file}); closing the loop ends the server.
 *
 * <p>Needs {@code npx}; run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.McpAgentLoopDemo}
 */
public final class McpAgentLoopDemo {

    private McpAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("mcp-demo").toRealPath();
        Files.writeString(workspace.resolve("todo.txt"), "water the plants\nanswer the mail\n");

        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("You work in the directory " + workspace + ". Use absolute paths with the tools, "
                        + "then answer in one sentence.")
                .mcpServer(McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem",
                        workspace.toString()))
                // An MCP tool asks before it runs; this program allows the two its task needs.
                .permissionRule(PermissionRule.allow("fs_read_text_file"), PermissionRule.allow("fs_write_file"))
                .build()) {

            String task = "Read todo.txt and write its first item to done.txt.";
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), McpAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
            System.out.println("done.txt: " + Files.readString(workspace.resolve("done.txt")).strip());
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName());
            default -> { }
        }
    }
}
