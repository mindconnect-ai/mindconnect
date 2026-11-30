# mc-agent-management-demo

**Management user:** A Java developer whose agents work in directories — a coding agent in a
project — and who wants what the files there say to count: the user's standing instructions, the
project's, their skills and the project's own agents. Still inside their own program, without a
server.

`SessionRuntimeBuilder` (`mc-agent-session-builder`) puts the runtime together, as in
[`mc-agent-session-demo`](../mc-agent-session-demo); the plugins of `mc-agent-management` read the
directories. Every demo is one class with a `main`; nothing else is written by the user.

## Project directory

[`ProjectDirectoryDemo`](src/main/java/ai/mindconnect/demo/management/ProjectDirectoryDemo.java)
writes a home (a temporary directory, not `~/.mindconnect`) with an `AGENTS.md` and the skill
`commit-message`, and a project with its own `AGENTS.md`, the skill `java-test` under
`.mindconnect/skills`, the agent `verifier` under `.mindconnect/agents` and a bug. A coding agent
fixes the bug in a session that works in the project:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .tools(BuiltInTools.in(project))
        .plugin(new DirectoryPromptPlugin())
        .setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, home.toString())
        .plugin(new SkillSourcePlugin())
        .setting(SkillSourcePlugin.USER_SKILLS, home.resolve("skills").toString())
        .plugin(new ProjectAgentPlugin())
        .build()) {
    Session session = runtime.sessionService().open(new SessionSpec(SessionSpec.LOCAL_USER, null, coder,
            Map.of(ManagedSession.WORKING_DIRECTORY, project.toString())));
    ...
}
```

| Plugin | What it reads |
|--------|---------------|
| `DirectoryPromptPlugin` | the home's `AGENTS.md` (`USER_INSTRUCTIONS`), then the working directory's, into the system prompt |
| `SkillSourcePlugin` | the home's skills (`USER_SKILLS`) and the working directory's `.mindconnect/skills`; the project's win |
| `ProjectAgentPlugin` | the working directory's `.mindconnect/agents/<name>.md` as sub-agents, their tools cut from the caller's |

The output names each skill loaded and where it came from, each sub-agent called, then the answer.

## Run

The demo makes paid calls to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ProjectDirectoryDemo
```

## What it pulls in

```
mc-agent-management-demo
+- mc-agent-session-builder       -> the session runtime, the task queue, the default plugins
+- mc-llm-builder, mc-llm-model-standard   (the model, optional in the builders)
+- mc-agent-loop-tools, mc-agent-tools     (BuiltInTools and the shipped files and bash tools)
+- mc-agent-management, mc-agent-management-api   (the directory plugins, ManagedSession)
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```
