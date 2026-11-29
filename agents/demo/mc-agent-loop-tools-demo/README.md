# mc-agent-loop-tools-demo

**Library user with our tools:** A Java developer who wants an agent loop inside their own program,
with the tools mindconnect ships: files, bash and the web.

The agent loop as a plain library, like [`mc-agent-loop-demo`](../mc-agent-loop-demo/README.md), with
the shipped tools found on the classpath. No server, no storage.

## What it shows

[`BuiltInToolsAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/tools/BuiltInToolsAgentLoopDemo.java)
writes a file and checks it with bash, in a fresh temporary directory:

```java
try (AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .instructions("You work in a directory of your own. Use the tools, then answer in one sentence.")
        .toolPlugin(workspace, Map.of(), List.of("file_write", "file_read", "bash")::contains)
        .build()) {
```

```
  calls file_write {path=numbers.txt, content=1 2 3 4 5}
  calls bash {command=wc -l < numbers.txt && awk '{s+=$1} END {print s}' numbers.txt, timeout=120}
Done: wrote `numbers.txt`, and the bash output shows 5 lines and a sum of 15.
[COMPLETED after 3 round(s)]
```

- `toolPlugin(workingDirectory, settings, filter)` (needs `mc-agent-loop-tools`, optional in the
  builder) finds the tools of the `mc-agent-tools-*` modules on the classpath, gives them the settings
  they read by key (`tavilyApiKey` for `web_search`) and offers those the filter lets through. A loop
  with instructions and no agent offers every tool it has, so the filter picks them; a loop that runs
  an agent offers what the agent names.

[`ToolboxAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/tools/ToolboxAgentLoopDemo.java) puts
everything a bare loop can do into one program: the shipped tools (bash, files, web), bash only after
approval, a question to the user, a skill and a sub-agent read from directories in the resources, and
two turns on one conversation. It runs unattended. The same program in a session is `ToolboxDemo` of
[`mc-agent-session-demo`](../mc-agent-session-demo/README.md), with the same builder calls.

## Run

Paid calls to OpenAI, and for the toolbox to Tavily (without a Tavily key there is no `web_search`):

```bash
export OPENAI_API_KEY=... TAVILY_API_KEY=...
mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.BuiltInToolsAgentLoopDemo
mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.ToolboxAgentLoopDemo
```

## What it pulls in

The loop of `mc-agent-loop-demo`, plus `mc-agent-loop-tools` (the tools from the tool SPI),
`mc-agent-tools` (files, bash) and `mc-agent-tools-web` (web search and read; it brings the document
converter, see `doc/known-gaps.md`).

Tools from an MCP server: [`mc-agent-mcp-demo`](../mc-agent-mcp-demo/README.md).
