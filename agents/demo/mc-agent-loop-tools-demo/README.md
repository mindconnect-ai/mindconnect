# mc-agent-loop-tools-demo

**Library user with our tools:** A Java developer who wants an agent loop inside their own program,
with the tools mindconnect ships: files, bash and the web.

The agent loop as a plain library, like [`mc-agent-loop-demo`](../mc-agent-loop-demo/README.md),
but its tools are the real plugins, found on the classpath through the tool SPI. No harness, no
server, no storage.

## What it shows

[`AgentLoopWithToolPluginsDemo`](src/main/java/ai/mindconnect/demo/loop/tools/AgentLoopWithToolPluginsDemo.java) asks for a web
search, a note written to a file and the file shown with bash. Files and bash work in a fresh
temporary directory, which stays for a look:

```
workspace: /var/folders/.../T/mc-agent-loop-tools-demo9338344981918993854
tools: [file_list, file_read, file_write, grep, glob, bash, web_search, web_read]
> Search the web for the current Java LTS release and its release date. Write a short note ...
  calls web_search {query=current Java LTS release release date ..., max_results=5, include_content=true}
  web_search -> Provider answer (generated — treat as a lead, cite the sources below): The current Java LTS ...
  calls file_write {path=notes.md, content=Current Java LTS release: Java 25. ...}
  file_write -> Written 224 chars to /var/folders/.../notes.md
  calls bash {command=cat -n notes.md && echo '---' && wc -l notes.md}
  bash -> 1 Current Java LTS release: Java 25. ...
Done — I wrote the note to `notes.md` and showed it with its line count.
[COMPLETED after 4 round(s), 12999 tokens in, 190 out]
```

Run it (paid calls to OpenAI and Tavily; the keys come from `OPENAI_API_KEY` and `TAVILY_API_KEY`
in the environment or the repository's `mc.env`; without a Tavily key there is no `web_search`):

```bash
mvn -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.AgentLoopWithToolPluginsDemo
```

## How it reads

```java
try (LlmRuntime llm = openAi();
     AgentLoopPluginToolResolver tools = AgentLoopPluginToolResolver.load(workspace,
             Map.of("tavilyApiKey", McEnv.get("TAVILY_API_KEY", "")),
             List.of("file_list", "file_read", "file_write", "bash", "web_search", "web_read")::contains)) {

    AgentLoop loop = DefaultAgentLoop.of(LlmChatModelGateway.of(llm.chat(), "openai-mini"), "...", tools);

    TurnOutcome outcome = loop.start(
            TurnContext.of(new InMemoryTurnJournal(), Console::print),
            TurnMessage.user(DEFAULT_TASK));
}
```

- `AgentLoopPluginToolResolver.load` finds every tool plugin on the classpath through the tool SPI, gives
  them the settings they read by key and offers those the filter lets through. A plugin tool is a
  loop tool; the loop has no caller, so the tools are made for nobody in particular, and files and
  bash work below the workspace, their base directory. The filter is asked on every call, so it may follow settings. Closing it closes the plugins.
- `DefaultAgentLoop.of` puts the loop together: each round asks the model and runs the tools the
  resolver names on the loop's thread.
- `TurnContext.of` is a turn with a fresh request id and no steering; `Console` prints what the
  turn reports.

## What it pulls in

Nine dependencies in `pom.xml` and a logger; 138 jars at run time, 22 of them for the MCP demo. 87 of them come with
`mc-agent-tools-web` through `mc-agent-tools-document`: Tika with its standard parsers, PDFBox and
POI, which `web_read` uses to turn pages and documents into text.

```
mc-agent-loop-tools-demo
+- mc-agent-loop, mc-agent-loop-llm, mc-llm-gateway, mc-llm-providers   (as in mc-agent-loop-demo)
+- mc-agent-loop-tools         -> mc-agent-loop-api, mc-agent-tool (AgentLoopPluginToolResolver)
+- mc-agent-tools              -> mc-agent-tool -> mc-agent-tool-api -> mc-agent-domain, mc-schema
+- mc-agent-tools-web          -> mc-agent-tools-document -> jsoup, tika-core,
|                                 tika-parsers-standard-package, pdfbox, poi-ooxml, ...
+- mc-agent-tools-mcp, mc-mcp-gateway-local -> mc-mcp-proxy -> the MCP SDK, reactor-core   (McpAgentLoopDemo)
\- slf4j-simple (runtime)
```

## What is in the way

- **A setting is found by trial.** That `web_search` reads `tavilyApiKey` shows only in its
  factory's code.
- **The web tools bring a document converter.** 87 jars for `web_read`; a program that only
  searches takes them too.
- **Log4j complains.** Something in the document converter's tree logs through the Log4j API and
  finds no provider; the demo runs anyway.

## The whole toolbox

[`ToolboxAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/tools/ToolboxAgentLoopDemo.java) puts everything a
bare loop can do into one program: the real tools (bash, files, web), bash only after approval, a question
to the user, a skill and a sub-agent read from directories in the resources, and two turns on one
conversation. Tools, skills, agents and the agent itself are stated exactly as in the session demo
`ToolboxSdkDemo` of `mc-agent-sdk-demo`, and `InMemoryAgentLoop.builder()` takes them with the same calls as
`AgentRuntime.builder()` there — `model`, `agent`, `toolResolver`, `skillResolver`, `agentResolver`,
`permissionRule` —, offering the agent only the tools, skills and sub-agents it names. It runs unattended: the user's answer is the program argument,
every approval is given.

```bash
mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.ToolboxAgentLoopDemo -Dexec.args="the Java team"
```


## Tools from an MCP server

[`McpAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/tools/McpAgentLoopDemo.java) gives the loop the
tools of the reference filesystem MCP server, started on this machine through `npx` and working in a fresh
temporary directory. The demo registers the server with a `LocalMcpGateway`, hands the gateway to the tool
environment, and the MCP plugin offers the server's tools as `fs_*`. The loop has no session, so the MCP tools
run on a connection that lasts as long as the tool resolver; closing it ends the connection.

```
tools: [fs_list_directory, fs_list_allowed_directories, fs_read_media_file, fs_write_file, ...]
  calls fs_list_directory {path=/private/var/folders/.../mcp-loop-demo1180428075813995024}
  calls fs_read_text_file {path=/private/var/folders/.../todo.txt}
  fs_list_directory -> [FILE] todo.txt
  fs_read_text_file -> water the plants answer the mail
  calls fs_write_file {path=/private/var/folders/.../done.txt, content=water the plants}
  fs_write_file -> Successfully wrote to /private/var/folders/.../done.txt
  ...
[COMPLETED after 4 round(s)]
```

Run it (needs `npx`; a paid call to OpenAI, the key from `OPENAI_API_KEY` in the environment or `mc.env`):

```bash
mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.McpAgentLoopDemo
```
