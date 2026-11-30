# mc-agent-management-demo

**Management user:** A Java developer whose agents work in directories — a coding agent in a
project — and who wants what the files there say to count: the user's standing instructions, the
project's, their skills and the project's own agents. Still inside their own program, without a
server.

`LocalManagementRuntimeBuilder` (`mc-agent-management-builder`) puts one installation together under
a home directory: the session runtime of [`mc-agent-session-demo`](../mc-agent-session-demo), the
sessions and agents on files, the built-in tools and the plugins of `mc-agent-management` that read
the directories. Every demo is one class with a `main`; nothing else is written by the user.

## Project directory

[`ProjectDirectoryDemo`](src/main/java/ai/mindconnect/demo/management/ProjectDirectoryDemo.java)
writes a home (a temporary directory, not `~/.mindconnect`) with an `AGENTS.md` and the skill
`commit-message`, and a project with its own `AGENTS.md`, the skill `java-test` under
`.mindconnect/skills`, the agent `verifier` under `.mindconnect/agents` and a bug. A coding agent
fixes the bug in a session that works in the project:

```java
try (ManagementRuntime installation = new LocalManagementRuntimeBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .home(home)
        .build()) {
    SessionRuntime runtime = installation.sessionRuntime();
    Session session = runtime.sessionService().open(SessionSpec.of(coder).inDirectory(project));
    ...
}
```

| What the builder reads | Where |
|------------------------|-------|
| standing instructions | the home's `AGENTS.md`, then the working directory's, into the system prompt |
| skills | the home's `skills/` and the working directory's `.mindconnect/skills`; the project's win |
| a project's agents | the working directory's `.mindconnect/agents/<name>.md` as sub-agents the coder need not name, their tools cut from the caller's |

The output names each skill loaded and where it came from, each sub-agent called, then the answer.

## Parallel sessions

[`ParallelSessionsDemo`](src/main/java/ai/mindconnect/demo/management/ParallelSessionsDemo.java)
opens three sessions for the local user and sets a question going in each without waiting
(`followUp`). One subscription for the user, `installation.subscribe(SessionSpec.LOCAL_USER, listener)`,
hears all three; each line is an event prefixed with the first characters of its session's id, so the
turns are seen to interleave, and each session's answer is printed as one line when its turn ends. It ends once the subscription has heard each turn end.

## Run

The demos make paid calls to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ProjectDirectoryDemo
mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ParallelSessionsDemo
```

## What it pulls in

```
mc-agent-management-demo
+- mc-agent-management-builder    -> the session builder, the management and its directory plugins,
|                                     the stores on files, BuiltInTools and the shipped files and bash tools
+- mc-llm-builder, mc-llm-model-standard   (the model, optional in the builders)
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```
