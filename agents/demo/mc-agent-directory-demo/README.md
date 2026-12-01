# mc-agent-directory-demo

**Developer whose agents work in directories:** A Java developer whose agents work in directories — a coding agent in a
project — and who wants what the files there say to count: the user's standing instructions, the
project's, their skills and the project's own agents. Still inside their own program, without a
server.

`DirectorySessionRuntimeBuilder` (`mc-agent-session-directory-builder`) puts the session runtime of
[`mc-agent-session-demo`](../mc-agent-session-demo) together under a home directory: the sessions on
files, the built-in tools and the adapters of `mc-agent-session-directory` that read the
directories. No management, no stored agents — for the same files with stored agents, users and
namespaces take `ManagementRuntimeBuilder.home(...)`, as the `mc` command does. Every demo is one class with a `main`; nothing else is written by the user.

## Project directory

[`ProjectDirectoryDemo`](src/main/java/ai/mindconnect/demo/directory/ProjectDirectoryDemo.java)
writes a home (a temporary directory, not `~/.mindconnect`) with an `AGENTS.md` and the skill
`commit-message`, and a project with its own `AGENTS.md`, the skill `java-test` under
`.mindconnect/skills`, the agent `verifier` under `.mindconnect/agents` and a bug. A coding agent
fixes the bug in a session that works in the project:

```java
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .home(home)
        .permissionRule(PermissionRule.allow("bash"), PermissionRule.allow("file_write"),
                PermissionRule.allow("file_edit"))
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

Commands and file changes ask before they run unless a rule allows them; the demo's project is a
temporary directory, so it allows `bash`, `file_write` and `file_edit`.

The output names, each line with the agent it is of, each tool called, each skill loaded and each
sub-agent started, with where it came from — read off the events (`SkillPlugin.SKILL_LOADED`,
`SubAgentStarted.origin()`), not off paths — then the answer. The verifier reads the same
`AGENTS.md` files and may load skills too; it is never offered itself.

## Parallel sessions

[`ParallelSessionsDemo`](src/main/java/ai/mindconnect/demo/directory/ParallelSessionsDemo.java)
opens three sessions for the one user of the machine (`SessionSpec.LOCAL_USER`) and sets a question going in each without waiting
(`followUp`). One subscription for the user, `runtime.subscribe(SessionSpec.LOCAL_USER, listener)`,
hears all three; each line is an event prefixed with the first characters of its session's id, so the
turns are seen to interleave, and each session's answer is printed as one line when its turn ends. It ends once the subscription has heard each turn end.

## The company's harness

[`CompanyHarnessDemo`](src/main/java/ai/mindconnect/demo/directory/CompanyHarnessDemo.java) adds a
department's parts in one builder chain: a company agent with house instructions, an own tool that
looks a ticket up, a skill given in code, a permission rule that takes `bash` away, and a plugin that
writes every tool call to an audit line (`SessionHook.TOOL_CALL`).

## Company rules a developer cannot loosen

[`CompanyPolicyDemo`](src/main/java/ai/mindconnect/demo/directory/CompanyPolicyDemo.java) is for a
department that ships its own harness. Of the permission rules of every source that cover a tool the
strongest holds — deny beats ask every time beats ask beats allow — whatever their order. The company's
plugin contributes one `PermissionRuleSource`, and the developer's `allow` in their `settings.json`
cannot loosen it. The demo writes a read-only company file that forbids `bash` and makes `file_write`
ask every time, and a home `settings.json` that allows both. It answers each approval "allow always",
which a rule that asks every time does not remember, so the second turn asks again:

```
company {"permissions": {"deny": ["bash"], "askEveryTime": ["file_write"]}}
home    {"permissions": {"allow": ["bash", "file_write"]}}
> Write notes.txt containing 'hello', then show it with `cat notes.txt` in bash.
  offered: [file_write, file_read]
  asks: file_write {path=notes.txt, content=hello} -> allow always (answered by the demo)
  offered: [file_write, file_read]
  file_write -> ...
I wrote notes.txt, but I cannot run bash here.
[COMPLETED]
> Append ' again' to notes.txt.
  offered: [file_write, file_read]
  asks: file_write {...} -> allow always (answered by the demo)
  ...
[COMPLETED]
```

`CompanyPolicyDemoTest` checks it with a scripted model and no model call: rules given in code hold
against the home file's `allow` too, and their `ask` is satisfied by "allow always"; the company's ask
every time is not.

## Run

The demos make paid calls to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.ProjectDirectoryDemo
mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.ParallelSessionsDemo
mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.CompanyHarnessDemo
mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.CompanyPolicyDemo
```

## What it pulls in

```
mc-agent-directory-demo
+- mc-agent-session-directory-builder              -> the directory builder, the directory adapters
+- mc-agent-bundle (type pom)  -> the session builder, the model, the sessions on files,
|                                 BuiltInTools and the shipped files, bash and web tools
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```
