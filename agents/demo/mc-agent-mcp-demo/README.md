# mc-agent-mcp-demo

**Library user with MCP servers:** A Java developer who wants an agent loop inside their own program,
with the tools of MCP servers, and nothing to register anywhere.

## What it shows

[`McpAgentLoopDemo`](src/main/java/ai/mindconnect/demo/mcp/McpAgentLoopDemo.java) starts the reference
filesystem server on this machine through `npx`, over a fresh temporary directory:

```java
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
        .build()) {
```

```
> Read todo.txt and write its first item to done.txt.
  calls fs_read_text_file
  calls fs_write_file
Done.
[COMPLETED after 3 round(s)]
done.txt: water the plants
```

[`RemoteMcpAgentLoopDemo`](src/main/java/ai/mindconnect/demo/mcp/RemoteMcpAgentLoopDemo.java) does the
same with a remote server, DeepWiki, over streamable HTTP: `McpServer.http("deepwiki",
"https://mcp.deepwiki.com/mcp")`. A server that wants a token gets it with
`.withHeader("Authorization", "Bearer " + token)`.

- The id heads the server's tool names (`fs_read_text_file`); `withEnvironment(name, value)` and
  `withHeader(name, value)` add what a server needs.
- `mcpServer(server…)` (needs `mc-agent-tools-mcp`, optional in the builder) connects a server the
  first time its tools are asked for; closing the loop ends the connection.

## Run

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.McpAgentLoopDemo
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.RemoteMcpAgentLoopDemo
```

The first needs `npx`. No Spring at run time: the loop builder, the LLM gateway, and for MCP the
gateway, its proxy and the MCP SDK.
