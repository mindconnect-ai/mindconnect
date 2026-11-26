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
    Session session = runtime.sessions().open(new SessionSpec(UserId.of("demo"), null, assistant, Map.of()));
    runtime.turns().submit(TurnRequest.text(session.id(), "What time is it in Tokyo?"));
}
```

```bash
mvn -f agents/demo/mc-agent-sdk-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.sdk.SdkDemo
```
