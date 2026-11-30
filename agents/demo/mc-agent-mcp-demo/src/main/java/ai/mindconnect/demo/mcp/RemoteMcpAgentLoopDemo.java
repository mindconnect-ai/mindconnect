package ai.mindconnect.demo.mcp;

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
 * An agent loop with the tools of a remote MCP server: DeepWiki, which answers questions about public
 * GitHub repositories over streamable HTTP and needs no account. A server that wants a token gets it
 * with {@code McpServer.http(id, url).withHeader("Authorization", "Bearer " + token)}.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.RemoteMcpAgentLoopDemo}
 */
public final class RemoteMcpAgentLoopDemo {

    private RemoteMcpAgentLoopDemo() {
    }

    public static void main(String[] args) {
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("Use the DeepWiki tools, then answer in two sentences.")
                .mcpServer(McpServer.http("deepwiki", "https://mcp.deepwiki.com/mcp"))
                // An MCP tool asks before it runs; DeepWiki's only read, and this program allows them.
                .permissionRule(PermissionRule.allow("deepwiki_read_wiki_structure"),
                        PermissionRule.allow("deepwiki_read_wiki_contents"), PermissionRule.allow("deepwiki_ask_wiki_question"))
                .build()) {

            String task = "Which transports does the repository modelcontextprotocol/java-sdk support?";
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), RemoteMcpAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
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
