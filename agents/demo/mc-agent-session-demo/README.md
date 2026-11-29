# mc-agent-session-demo

**Runtime user:** A Java developer who wants more than the loop — agents and sessions kept for them,
turns run by an engine — still inside their own program, without a server. This demo goes through
the runtime's API alone, wired by hand, to see how it holds up without the builder on top;
[`mc-agent-sdk-demo`](../mc-agent-sdk-demo/README.md) runs the same agent through `SessionRuntimeBuilder`.

## What it shows

[`RuntimeApiDemo`](src/main/java/ai/mindconnect/demo/session/RuntimeApiDemo.java) opens a session for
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
mvn -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.RuntimeApiDemo
```

[`ToolPluginsRuntimeDemo`](src/main/java/ai/mindconnect/demo/session/ToolPluginsRuntimeDemo.java) gives
the agent our real tools — files, bash, web search — through `SessionToolRegistryResolver` from
`mc-agent-plugin-toolregistry`, and asks for a note from the web, shown with bash:

```
  calls web_search {query=current Java LTS release release date official, ...}
  calls file_write {path=notes.md, content=Current Java LTS release: Java 25, released on September 16, 2025. ...}
  calls bash {command=wc -l notes.md && cat -n notes.md, timeout=120}
  bash -> 2 notes.md 1 Current Java LTS release: Java 25, released on September 16, 2025. 2 Source: ...
[COMPLETED]
```

[`SubAgentRuntimeDemo`](src/main/java/ai/mindconnect/demo/session/SubAgentRuntimeDemo.java) gives the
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

[`ApprovalRuntimeDemo`](src/main/java/ai/mindconnect/demo/session/ApprovalRuntimeDemo.java) lets the
agent write files freely but makes every bash command wait for the console: `y` allows it once, `a`
for the rest of the session, anything else refuses it and goes to the model as the reason. The
permission capability stops the turn; `TurnService.resume` carries the answer back:

```
  calls file_write {path=hello.txt, content=hello}
  calls bash {command=pwd && ls -la && echo '--- hello.txt ---' && cat hello.txt}
  allow bash {command=pwd && ls -la && ...}? [y/a/n] no shell today
  bash failed: The user did not approve this call: no shell today
I wrote `hello.txt` containing `hello`.
I couldn’t run the bash listing/content command because shell execution isn’t approved in this session.
[COMPLETED]
```

[`SkillRuntimeDemo`](src/main/java/ai/mindconnect/demo/session/SkillRuntimeDemo.java) gives the agent
two skills, our commit-message style and our release-notes style. The skill capability lists them in the
agent's instructions and offers the `skill` tool; asked for a commit message, the agent loads the one it
needs and writes in that style. The skills come from `SkillResolver.of(...)`, contributed by a small
plugin beside `SkillPlugin`:

```
  calls skill {name=commit-message}
  skill -> Write the commit message in our house style: - The subject says what the change makes true, ...
Config loader falls back to the environment for OPENAI_API_KEY

The loader no longer throws a NullPointerException when mc.env does not
contain an OPENAI_API_KEY entry. It now uses the process environment as
a fallback, which makes missing config files safer to handle.
[COMPLETED]
```

```bash
mvn -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ToolPluginsRuntimeDemo
mvn -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SubAgentRuntimeDemo
mvn -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SkillRuntimeDemo
mvn -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ApprovalRuntimeDemo
```

## What the user writes

| Class | What it is |
|-------|------------|
| `RuntimeApiDemo` | the program: an `AgentDefinition`, `SessionService.open`, `TurnService.submit`, the session's stream |
| `ToolPluginsRuntimeDemo`, `SubAgentRuntimeDemo`, `ApprovalRuntimeDemo` | the programs with the tool plugins, with a sub-agent, and with a tool that waits for approval |
| `LocalAgentRuntime` | the runtime put together on the plugin kernel: scope, task queue, prompt renderer, tools and agents as a host plugin, then the mappers, the session store, the model, the engine and the capabilities given |
| `OpenAi`, `TurnConsole` | the model the demos ask, and following a turn on the session's stream — answering its approval requests and resuming it |

`LocalAgentRuntime` is what `SessionRuntimeBuilder` does for its user; here it is the user's.

## What it pulls in

Eleven dependencies in `pom.xml` and a logger; 43 jars at run time, 29 of them mindconnect modules.
`web_read` reads HTML itself; documents (PDF, Word) only with `mc-agent-tools-document` on the
classpath, which this demo does not take. The session-builder demo takes 47, the capabilities all installed.

## What is in the way

- **The plugin kernel shows.** Without the SDK the user installs plugins by name and provides
  `ScopeSupplier`, `TaskQueue` and `PromptRenderer` by hand — services whose need shows only when
  `registry.start()` fails.
- **A scope and a namespace for one program.** The engine asks for a `ScopeSupplier`, though a
  program of its own has one namespace.
- **The agent is given twice in spirit.** The tools the agent may use are named in its
  `ToolBinding`s, the tools themselves contributed as a `SessionToolResolver` elsewhere.
- **Sub-agents take a capability and a second resolver.** The sub-agent is contributed as an
  `SessionAgentResolver`, the grant is metadata on the caller (`AgentMetadata.withSubAgents`).
- **Waiting for a turn takes a stream and a queue.** `TurnService.submit` returns at once; the
  answer comes as a `Done` event on the session's stream. A turn that asks for approval sends one
  `ApprovalRequested` per call and then `Waiting`; the caller collects them, answers each by its
  request id and calls `resume` — a small state machine every caller writes again.
- **Approval is metadata on a binding.** Whether a tool waits for a person is
  `ToolBinding("bash", false, Map.of(AgentMetadata.NEEDS_APPROVAL, true))`, a key of the
  capability inside the runtime API's type.
- **okhttp after the end.** Under `exec:java` an HTTP/2 thread of okhttp still shuts its connection
  down after the program's class loader is gone and logs a `NoClassDefFoundError`; the turns are done.
