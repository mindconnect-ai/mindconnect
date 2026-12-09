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
                .model("gpt-6-luna")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .instructions("You work in a directory of your own. Use the tools, then answer in one sentence.")
        .builtInTools(BuiltInTools.in(workspace).only("file_write", "file_read", "bash"))
        .permissionRule(PermissionRule.allow("file_write"), PermissionRule.allow("bash"))
        .build()) {
```

A tool that changes something (writing files, running commands) asks before it runs unless a rule
allows it ([what asks for approval by default](../../../website/docs/agents/embedding.md#which-calls-ask));
this demo works in a directory of its own, so it allows the two.

```
  calls file_write {path=numbers.txt, content=1 2 3 4 5}
  calls bash {command=wc -l < numbers.txt && awk '{s+=$1} END {print s}' numbers.txt, timeout=120}
Done: wrote `numbers.txt`, and the bash output shows 5 lines and a sum of 15.
[COMPLETED]
```

- `builtInTools(BuiltInTools.in(workingDirectory))` (needs `mc-agent-loop-tools`, optional in the builder)
  finds the tools of the `mc-agent-tools-*` modules on the classpath. A loop with instructions and no
  agent offers every tool it has, so `only(...)` picks them; a loop that runs an agent offers what the
  agent names. What a tool reads is a typed setting of the tool, given with `setting(...)`:
  `setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))`; without it `web_search`
  is not offered.

Everything at once — the shipped tools, approvals, a question to the user, a skill and a sub-agent from
directories — is `ToolboxDemo` of [`mc-agent-session-demo`](../mc-agent-session-demo/README.md); the loop
builder takes the same calls.

## Run

Paid calls to OpenAI:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.BuiltInToolsAgentLoopDemo
```

## What it pulls in

One dependency, `mc-agent-bundle` (type pom, version from `mc-bom`): the loop of
`mc-agent-loop-demo` with `mc-agent-loop-tools` (the tools from the tool SPI), `mc-agent-tools-builtin`
(files, bash) and `mc-agent-tools-web` (web search and read; it brings the document converter, see
`doc/known-gaps.md`).

Tools from an MCP server: [`mc-agent-mcp-demo`](../mc-agent-mcp-demo/README.md).
