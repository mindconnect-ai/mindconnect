# mc-agent-mcp-demo

**Library user with MCP servers:** A Java developer who wants an agent loop inside their own program,
with the tools of MCP servers beside the tools mindconnect ships, and nothing to register anywhere.

The agent loop as a plain library, like [`mc-agent-loop-tools-demo`](../mc-agent-loop-tools-demo/README.md),
with MCP servers named in code. No harness, no server, no storage.

## What it shows

[`McpAgentLoopDemo`](src/main/java/ai/mindconnect/demo/mcp/McpAgentLoopDemo.java) gives the loop bash from our
plugins and the reference filesystem MCP server, started on this machine through `npx`. Both work in a fresh
temporary directory:

```java
try (AgentLoop loop = new AgentLoopBuilder()
        .model(OpenAi.config())
        .instructions(instructions)
        .toolPlugin(workspace, Map.of(), List.of("bash")::contains)
        .mcpServer(McpServer.process("fs",
                "npx", "-y", "@modelcontextprotocol/server-filesystem", workspace.toString()))
        .build()) {
    ...
}
```

```
  calls fs_read_text_file {path=.../todo.txt}
  fs_read_text_file -> water the plants answer the mail
  calls fs_write_file {path=.../done.txt, content=water the plants}
  fs_write_file -> Successfully wrote to .../done.txt
  calls bash {command=cd ... && printf 'todo.txt (%s lines):\n' "$(wc -l < todo.txt)" && cat todo.txt && ...}
  bash -> todo.txt ( 2 lines): water the plants answer the mail done.txt ( 1 lines): water the plants
[COMPLETED after 4 round(s)]
```

[`RemoteMcpAgentLoopDemo`](src/main/java/ai/mindconnect/demo/mcp/RemoteMcpAgentLoopDemo.java) does the same with a
remote server, DeepWiki, reached over streamable HTTP: `McpServer.http("deepwiki", "https://mcp.deepwiki.com/mcp")`.
A server that wants a token gets it with `.withHeader("Authorization", "Bearer " + token)`.

Run them (paid calls to OpenAI, the key from `OPENAI_API_KEY` in the environment or the repository's `mc.env`;
the first needs `npx`):

```bash
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.McpAgentLoopDemo
mvn -q -f agents/demo/mc-agent-mcp-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.mcp.RemoteMcpAgentLoopDemo
```

## How it reads

- `McpServer.process(id, command…)` and `McpServer.http(id, url)` name a server; the id heads its tools' names
  (`fs_read_file`). `withEnvironment(name, value)` and `withHeader(name, value)` add what the server needs.
- `mcpServer(server…)` (it needs `mc-agent-tools-mcp`, optional in the builder) builds the gateway, its
  connections and an in-memory registry through `McpToolResolver`. A server starts the first time its tools are
  asked for; its connection lasts as long as the loop.
- The builder offers each tool name once, from the first source that has it, and closing the loop closes every
  source — the plugin registry and the MCP servers — even when one fails.

## What it pulls in

51 jars at run time, no Spring among them: the loop builder and the LLM gateway, our file and bash plugins, and for MCP
the gateway, its proxy, the MCP SDK (with Jackson 3 and Reactor).
