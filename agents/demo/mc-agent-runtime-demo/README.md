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

## What the user writes

| Class | What it is |
|-------|------------|
| `RuntimeApiDemo` | the program: an `AgentDefinition`, `SessionService.open`, `TurnService.submit`, the session's stream |
| `LocalAgentRuntime` | the runtime put together on the plugin kernel: scope, task queue, prompt renderer and tools as a host plugin, then the mappers, the session store, the model and the engine |

`LocalAgentRuntime` is what the SDK does for its user; here it is the user's.

## What it pulls in

Six dependencies in `pom.xml` and a logger; 35 jars at run time, 20 of them mindconnect modules.
The SDK demo takes 41: the capabilities, the SDK and what they bring (`mc-agent-tool-spi`,
`mc-schema`, `mc-agent-jackson`, `mc-llm-jackson`).

## What is in the way

- **The plugin kernel shows.** Without the SDK the user installs plugins by name and provides
  `ScopeSupplier`, `TaskQueue` and `PromptRenderer` by hand — services whose need shows only when
  `registry.start()` fails.
- **A scope and a namespace for one program.** The engine asks for a `ScopeSupplier`, though a
  program of its own has one namespace.
- **The agent is given twice in spirit.** The tools the agent may use are named in its
  `ToolBinding`s, the tools themselves contributed as a `ToolResolver` elsewhere.
- **Waiting for a turn takes a stream and a future.** `TurnService.submit` returns at once; the
  answer comes as a `Done` event on the session's stream.
- **okhttp after the end.** Under `exec:java` an HTTP/2 thread of okhttp still shuts its connection
  down after the program's class loader is gone and logs a `NoClassDefFoundError`; the turns are done.
