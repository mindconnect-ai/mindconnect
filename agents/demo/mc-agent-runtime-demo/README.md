# mc-agent-runtime-demo

**Runtime user:** A Java developer who wants more than the loop — agents and sessions kept for them,
turns run by an engine — still inside their own program, without a server. This demo goes through
the runtime's API alone, to see how it holds up without the SDK on top;
[`mc-agent-sdk-demo`](../mc-agent-sdk-demo/README.md) runs the same agent through the SDK.

## What it shows

[`RuntimeApiDemo`](src/main/java/ai/mindconnect/demo/runtime/RuntimeApiDemo.java) opens a session for
an agent and submits two turns; it follows the session's stream until each turn is done:

```
> What time is it in Tokyo and in New York?
  calls current_time {zone=Asia/Tokyo}
  calls current_time {zone=America/New_York}
It’s 08:25 AM on Fri, Nov 27, 2026 in Tokyo and 06:25 PM on Thu, Nov 26, 2026 in New York.
[COMPLETED]

> And in Berlin?
  calls current_time {zone=Europe/Berlin}
It’s 12:25 AM on Fri, Nov 27, 2026 in Berlin.
[COMPLETED]
```

```bash
mvn -f agents/demo/mc-agent-runtime-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.runtime.RuntimeApiDemo
```

[`ToolPluginsRuntimeDemo`](src/main/java/ai/mindconnect/demo/runtime/ToolPluginsRuntimeDemo.java) gives
the agent our real tools — files, bash, web search — and asks for a note from the web, shown with bash:

```
  calls web_search {query=current Java LTS release release date official, ...}
  calls file_write {path=notes.md, content=Current Java LTS release: Java 25, released on September 16, 2025. ...}
  calls bash {command=wc -l notes.md && cat -n notes.md, timeout=120}
  bash -> 2 notes.md 1 Current Java LTS release: Java 25, released on September 16, 2025. 2 Source: ...
[COMPLETED]
```

[`SubAgentRuntimeDemo`](src/main/java/ai/mindconnect/demo/runtime/SubAgentRuntimeDemo.java) gives the
assistant no web access and a researcher as its sub-agent; the sub-agent capability hands it
`run_agent`, and the researcher works in a session of its own, under the assistant's:

```
  hands over to web-researcher
    (sub-agent)   calls web_search {query=site:openjdk.org latest stable OpenJDK release ...}
    (sub-agent)   calls web_read {url=https://wiki.openjdk.org/...}
    (sub-agent)   web_read -> Error: HTTP 403 for https://wiki.openjdk.org/... This site refuses automated access.
    (sub-agent)   calls web_search {query=site:openjdk.org jdk 21.0.13.1 GA ...}
  run_agent -> The latest stable OpenJDK release I found is OpenJDK 21.0.13.1, published on 2026-11-17. ...
The latest stable OpenJDK release is OpenJDK 21.0.13.1, published on 2026-11-17.
[COMPLETED]
```

```bash
mvn -f agents/demo/mc-agent-runtime-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.runtime.ToolPluginsRuntimeDemo
mvn -f agents/demo/mc-agent-runtime-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.runtime.SubAgentRuntimeDemo
```

## What the user writes

| Class | What it is |
|-------|------------|
| `RuntimeApiDemo` | the program: an `AgentDefinition`, `SessionService.open`, `TurnService.submit`, the session's stream |
| `ToolPluginsRuntimeDemo`, `SubAgentRuntimeDemo` | the programs with the tool plugins, and with a sub-agent |
| `LocalAgentRuntime` | the runtime put together on the plugin kernel: scope, task queue, prompt renderer, tools and agents as a host plugin, then the mappers, the session store, the model, the engine and the capabilities given |
| `PluginTools` | our tool plugins as the runtime's `ToolResolver`, for the tools an agent's bindings name, below one directory |
| `OpenAi`, `TurnConsole` | the model the demos ask, and following a turn on the session's stream |

`LocalAgentRuntime` is what the SDK does for its user; here it is the user's.

## What it pulls in

Nine dependencies in `pom.xml` and a logger; 126 jars at run time, 26 of them mindconnect modules.
Without the web tools it would be about 40: `mc-agent-tools-web` brings the document converter
(Tika, PDFBox, POI) for `web_read`. The SDK demo takes 41, the capabilities all installed.

## What is in the way

- **The plugin kernel shows.** Without the SDK the user installs plugins by name and provides
  `ScopeSupplier`, `TaskQueue` and `PromptRenderer` by hand — services whose need shows only when
  `registry.start()` fails.
- **A scope and a namespace for one program.** The engine asks for a `ScopeSupplier`, though a
  program of its own has one namespace.
- **The agent is given twice in spirit.** The tools the agent may use are named in its
  `ToolBinding`s, the tools themselves contributed as a `ToolResolver` elsewhere.
- **No runtime resolver for our tool plugins.** The one the server uses lives in
  `mc-agent-runtime-infrastructure`, with management, workflows and vector stores around it; the
  demo writes `PluginTools`, as the loop has `PluginToolResolver`.
- **Sub-agents take a capability and a second resolver.** The sub-agent is contributed as an
  `AgentResolver`, the grant is metadata on the caller (`SubAgentPlugin.withSubAgents`).
- **Waiting for a turn takes a stream and a future.** `TurnService.submit` returns at once; the
  answer comes as a `Done` event on the session's stream.
- **okhttp after the end.** Under `exec:java` an HTTP/2 thread of okhttp still shuts its connection
  down after the program's class loader is gone and logs a `NoClassDefFoundError`; the turns are done.
