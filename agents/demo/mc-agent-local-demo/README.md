# mc-agent-local-demo

**Local user:** A Java developer whose agents work in directories — a coding agent in a
project — and who wants what the files there say to count: the user's standing instructions, the
project's, their skills and the project's own agents. Still inside their own program, without a
server.

`LocalSessionRuntimeBuilder` (`mc-agent-local`) puts the session runtime of
[`mc-agent-session-demo`](../mc-agent-session-demo) together under a home directory: the sessions on
files, the built-in tools and the adapters of `mc-agent-session-directory` that read the
directories. No management, no stored agents. Every demo is one class with a `main`; nothing else is written by the user.

## Project directory

[`ProjectDirectoryDemo`](src/main/java/ai/mindconnect/demo/local/ProjectDirectoryDemo.java)
writes a home (a temporary directory, not `~/.mindconnect`) with an `AGENTS.md` and the skill
`commit-message`, and a project with its own `AGENTS.md`, the skill `java-test` under
`.mindconnect/skills`, the agent `verifier` under `.mindconnect/agents` and a bug. A coding agent
fixes the bug in a session that works in the project:

```java
try (SessionRuntime runtime = new LocalSessionRuntimeBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .home(home)
        .build()) {
    Session session = runtime.sessionService().open(SessionSpec.of(coder).inDirectory(project));
    ...
}
```

| What the builder reads | Where |
|------------------------|-------|
| standing instructions | the home's `AGENTS.md`, then the working directory's, into the system prompt |
| skills | the home's `skills/` and the working directory's `.mindconnect/skills`; the project's win |
| a project's agents | the working directory's `.mindconnect/agents/<name>.md` as sub-agents the coder need not name, their tools cut from the caller's |

The output names, each line with the agent it is of, each tool called, each skill loaded and each
sub-agent started, with where it came from — read off the events (`SkillPlugin.SKILL_LOADED`,
`SubAgentStarted.origin()`), not off paths — then the answer. The verifier reads the same
`AGENTS.md` files and may load skills too; it is never offered itself.

## Parallel sessions

[`ParallelSessionsDemo`](src/main/java/ai/mindconnect/demo/local/ParallelSessionsDemo.java)
opens three sessions for the local user and sets a question going in each without waiting
(`followUp`). One subscription for the user, `runtime.subscribe(SessionSpec.LOCAL_USER, listener)`,
hears all three; each line is an event prefixed with the first characters of its session's id, so the
turns are seen to interleave, and each session's answer is printed as one line when its turn ends. It ends once the subscription has heard each turn end.

## Company rules a developer cannot loosen

[`CompanyPolicyDemo`](src/main/java/ai/mindconnect/demo/local/CompanyPolicyDemo.java) is for a
department that ships its own harness. The rules of the user's `settings.json` are checked before the
rules given in code with `permissionRule(...)`, so a developer's `allow` beats a company `deny` there.
The company's own plugin enforces the company's rules at the tool hooks instead, where no settings file
is asked: it takes a forbidden tool out of what the model is offered (`SessionHook.TOOL_OFFER`) and
refuses or asks at every call (`SessionHook.TOOL_CALL`). The demo writes a read-only company file that
forbids `bash` and makes `file_write` ask, and a home `settings.json` that allows both:

```
company {"permissions": {"deny": ["bash"], "ask": ["file_write"]}}
home    {"permissions": {"allow": ["bash", "file_write"]}}
> Write notes.txt containing 'hello', then show it with `cat notes.txt` in bash.
  offered: [file_write, file_read]
  asks: file_write {path=notes.txt, content=hello} -> yes (answered by the demo)
  offered: [file_write, file_read]
  file_write -> ...
I wrote notes.txt, but I cannot run bash here.
[COMPLETED]
```

`CompanyPolicyDemoTest` checks both halves with a scripted model and no model call: a rule given in code
is loosened by the home file; the company plugin is not, not even by an answer "allow always".

## Run

The demos make paid calls to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-local-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.local.ProjectDirectoryDemo
mvn -q -f agents/demo/mc-agent-local-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.local.ParallelSessionsDemo
mvn -q -f agents/demo/mc-agent-local-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.local.CompanyPolicyDemo
```

## What it pulls in

```
mc-agent-local-demo
+- mc-agent-local    -> the session builder, the directory adapters, the sessions on files,
|                       BuiltInTools and the shipped files and bash tools
+- mc-llm-builder, mc-llm-model-standard   (the model, optional in the builders)
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```
