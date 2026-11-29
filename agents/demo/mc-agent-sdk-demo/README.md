# mc-agent-sdk-demo

**Runtime user, through the session builder:** A Java developer who wants the agent runtime with its
capabilities — skills, sub-agents, memory, approvals, tool search, guards — inside their own
program, assembled for them.

[`SdkDemo`](src/main/java/ai/mindconnect/demo/sdk/SdkDemo.java) runs the same agent and the same two
turns as [`mc-agent-session-demo`](../mc-agent-session-demo/README.md), the short way:
`SessionRuntimeBuilder` (`mc-agent-session-builder`) puts the runtime together from a model and a tool,
and `runtime.ask(session, message)` returns the answer:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(OpenAi.key())
                .build())
        .tool(currentTime)
        .build()) {
    Session session = runtime.sessionService().open(SessionSpec.of(assistant));

    System.out.println(runtime.ask(session, "What time is it in Tokyo and in New York?"));
    System.out.println(runtime.ask(session, "And in Berlin?"));
}
```

```
It’s **03:15 AM in Tokyo** and **01:15 PM in New York**.
It’s **19:16 in Berlin**.
```

What `build()` returns is the runtime API's port `SessionRuntime`; `model(LlmConfig...)` needs `mc-llm-builder`
and `mc-llm-model-standard`, optional in the builder. `ask` throws a `TurnNotCompletedException` for a turn that ends without an answer, as the loop's `ask` does. The other demos take
`runtime.start(session, message, listener)` and `runtime.resume(turn, listener, answers)`, which return the
`Turn` and show the turn as it runs; both have forms without a listener.

```bash
mvn -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.SdkDemo
```

## An agent with skills

[`SdkSkillDemo`](src/main/java/ai/mindconnect/demo/sdk/SdkSkillDemo.java) is the runtime demo's skill
example on the builder. The builder takes each skill with `skill(...)` and installs the skill
capability itself; the agent loads `commit-message` when it is asked for a commit message:

```java
SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(OpenAi.config())
        .agent(assistant)
        .skill(COMMIT_MESSAGE)
        .skill(RELEASE_NOTES)
        .build();
```

```
  calls skill {name=commit-message}
Config loader falls back to the environment variable

The loader no longer throws when `mc.env` does not include an `OPENAI_API_KEY`
entry. It now uses the environment variable as a fallback so configuration still
loads cleanly in that case.
[COMPLETED]
```

```bash
mvn -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.SdkSkillDemo
```

What the builder makes easier than the runtime by hand: no plugin to write, the skills go straight to the
builder.

## A tool that waits for approval

[`SdkApprovalDemo`](src/main/java/ai/mindconnect/demo/sdk/SdkApprovalDemo.java) is the runtime demo's
approval example on the builder. The agent writes files freely; every bash command waits for the
console — `y` once, `a` for the session, anything else refuses it and goes to the model as the reason:

```java
SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(OpenAi.config())
        .agent(assistant)
        .toolPlugin(workspace, Map.of(), List.of("file_write", "bash")::contains)   // closed with the runtime
        .permissionRule(PermissionRule.ask("bash"))
        .build();
```

```
  calls file_write {path=hello.txt, content=hello}
  calls bash {command=pwd && ls -la && echo '--- hello.txt ---' && cat hello.txt, timeout=120}
  allow bash {...}? [y/a/n] no shell today
  bash failed: The user did not approve this call: no shell today
I wrote `hello.txt` with `hello`, but I couldn’t run the bash command because shell execution isn’t approved in this session.
[COMPLETED]
```

```bash
mvn -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.SdkApprovalDemo
```

What the builder makes easier than the runtime by hand: the permission capability is installed,
`permissionRule(PermissionRule.ask(tool))` asks without touching the agent's bindings, and `toolPlugin(...)` takes our
tool plugins (`mc-agent-loop-tools`, optional in the builder) and closes them with the runtime.

What is still in the way:

- **Answering approvals is the caller's state machine.** Collect the `ApprovalRequested` events,
  answer them by request id when the turn reports `Waiting`, call `TurnService.resume` — the same
  loop as in the runtime demo, written again.

## An agent that hands a task to a sub-agent

[`SdkSubAgentDemo`](src/main/java/ai/mindconnect/demo/sdk/SdkSubAgentDemo.java) is the runtime demo's
sub-agent example on the builder. The assistant has no web access and names a researcher as its
sub-agent; the builder installs the sub-agent capability, `agent(...)` makes the researcher known by
name, and the researcher's web tools come from our plugins:

```java
SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(OpenAi.config())
        .agent(assistant)                              // AgentMetadata.withSubAgents(..., List.of("web-researcher"))
        .agent(researcher)
        .toolPlugin(workspace, Map.of("tavilyApiKey", tavilyKey), List.of("web_search", "web_read")::contains)
        .build();
```

```
  hands over to web-researcher
    (sub-agent)   calls web_search {query=site:jdk.java.net latest stable OpenJDK release 2026 ...}
    (sub-agent)   calls web_read {url=https://jdk.java.net/27/release-notes, ...}
  run_agent -> As of 2026-11-27, the latest stable OpenJDK release is JDK 27.0.1.1 ...
The latest stable OpenJDK release I found is JDK 27.0.1.1, published on 2026-11-17.
[COMPLETED]
```

```bash
mvn -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.SdkSubAgentDemo
```

Compared with the runtime by hand, the builder spares the capability and the `SessionAgentResolver`: the
sub-agent is one more `agent(...)`. The grant is still metadata on the caller
(`AgentMetadata.withSubAgents`), a key the session level keeps in the runtime API. The web
tools read HTML themselves; a PDF found on the web is read only with `mc-agent-tools-document` on
the classpath, which this module does not take.

## The whole toolbox

[`ToolboxSdkDemo`](src/main/java/ai/mindconnect/demo/sdk/ToolboxSdkDemo.java) is `ToolboxAgentLoopDemo` of
`mc-agent-loop-tools-demo` in a session: the same tools, skills, sub-agents and agent, stated the same way,
handed to `SessionRuntimeBuilder` with the same calls the loop demo makes on `AgentLoopBuilder`:
`model`, `toolPlugin`, `tool`, `skillDirectory`, `agentDirectory`, `permissionRule`. The model is named once, on the
builder; the agent names none. A turn is
started and resumed with `runtime.start(...)` and `runtime.resume(...)` the way a loop's is; what the
session adds is that the runtime keeps the conversation, each sub-agent runs as a turn in a session of its
own, and the agent names the sub-agents it may call.

```bash
mvn -q -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.ToolboxSdkDemo -Dexec.args="the Java team"
```

