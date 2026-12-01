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
                .model("gpt-6-luna")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .instructions("You work in the directory " + workspace + ". Use absolute paths with the tools, "
                + "then answer in one sentence.")
        .mcpServer(McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem",
                workspace.toString()))
        .permissionRule(PermissionRule.allow("fs_read_text_file"), PermissionRule.allow("fs_write_file"))
        .build()) {
```

Every MCP tool asks before it runs unless a rule allows it; the program allows the two its task needs
([what asks for approval by default](../../../website/docs/agents/embedding.md#which-calls-ask)).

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

With `DirectorySessionRuntimeBuilder`, which has no `mcpServer(…)`, the same servers come in as
`.toolResolver(McpToolResolver.of(McpServer.process(…), McpServer.http(…)))` with `mc-agent-tools-mcp`
on the class path; [`DirectoryBuilderMcpTest`](src/test/java/ai/mindconnect/demo/mcp/DirectoryBuilderMcpTest.java)
shows it against `OrderMcpServer` with a scripted model.

[`UserMcpDemo`](src/main/java/ai/mindconnect/demo/mcp/UserMcpDemo.java) goes one level up: a session
runtime with `McpGatewayPlugin` and `FileMcpStorePlugin`, where a server is registered once on files
and a user's row `group:mcp/orders` in `UserToolService` switches its tools on for that user only. The
agent names no MCP tool. The server is [`OrderMcpServer`](src/main/java/ai/mindconnect/demo/mcp/OrderMcpServer.java),
a few lines on the MCP SDK, started with the demo's own `java`: no network, no `npx`.

## Run

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.McpAgentLoopDemo
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.RemoteMcpAgentLoopDemo
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:exec -Dexec.executable=java "-Dexec.args=-cp %classpath ai.mindconnect.demo.mcp.UserMcpDemo"
```

`UserMcpDemo` starts its MCP server with its own class path, so it runs in a JVM of its own (`exec:exec`).

The first needs `npx`. No Spring at run time: the loop builder, the LLM gateway, and for MCP the
gateway, its proxy and the MCP SDK.

## What it pulls in

Two dependencies, both type pom with their versions from `mc-bom`: `mc-agent-bundle` (loop, sessions,
model, built-in tools) and `mc-agent-mcp-bundle` (the MCP tools, the MCP gateway, the tool registry and
the user's tools on files); plus `slf4j-simple` at run time.
