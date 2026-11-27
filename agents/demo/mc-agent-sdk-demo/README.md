# mc-agent-sdk-demo

**Runtime user, through the SDK:** A Java developer who wants the agent runtime with its
capabilities — skills, sub-agents, memory, approvals, tool search, guards — inside their own
program, assembled for them.

[`SdkDemo`](src/main/java/ai/mindconnect/demo/sdk/SdkDemo.java) runs the same agent and the same two
turns as [`mc-agent-runtime-demo`](../mc-agent-runtime-demo/README.md), but lets
`AgentRuntime.builder()` put the runtime together:

```java
try (AgentRuntime runtime = AgentRuntime.builder()
        .model(llm.chat())
        .agent(assistant)
        .tool(currentTime())
        .build()) {
    Session session = runtime.sessions().open(SessionSpec.of(UserId.of("demo"), assistant));
    runtime.turns().submit(TurnRequest.text(session.id(), "What time is it in Tokyo?"));
}
```

```bash
mvn -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.SdkDemo
```

## A tool that waits for approval

[`SdkApprovalDemo`](src/main/java/ai/mindconnect/demo/sdk/SdkApprovalDemo.java) is the runtime demo's
approval example through the SDK. The agent writes files freely; every bash command waits for the
console — `y` once, `a` for the session, anything else refuses it and goes to the model as the reason:

```java
AgentRuntime runtime = AgentRuntime.builder()
        .model(llm.chat())
        .agent(assistant)
        .plugin(toolSource(tools))                     // our tool plugins, see below
        .permission("bash", PermissionEffect.ASK)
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

What the SDK makes easier than the runtime by hand: the permission capability is installed, and
`permission(tool, ASK)` asks without touching the agent's bindings.

What is still in the way:

- **No way in for a resolver.** The builder takes single tools (`tool(...)`); our tool plugins, an
  `AgentRuntimePluginToolResolver`, come in through a hand-made `Plugin` that contributes it.
- **Answering approvals is the caller's state machine.** Collect the `ApprovalRequested` events,
  answer them by request id when the turn reports `Waiting`, call `TurnService.resume` — the same
  loop as in the runtime demo, written again.
