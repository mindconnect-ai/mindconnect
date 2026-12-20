---
title: Coding harness on a home directory
description: A coding agent for one person on one machine — DirectorySessionRuntimeBuilder, the home and the project's AGENTS.md, skills, agents and settings.json, and a company harness on top.
---

# Coding harness on a home directory

Demos: `CompanyHarnessDemo`, `ProjectDirectoryDemo`, `CompanyPolicyDemo` and `ParallelSessionsDemo` in
`agents/demo/mc-agent-directory-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles) and [`mc-agent-session-directory-builder`](./dependencies.md#add-ons-without-a-bundle).

`DirectorySessionRuntimeBuilder` (`mc-agent-session-directory-builder`) builds a `SessionRuntime` with everything under one
home (`~/.mindconnect` unless `home(path)` says otherwise) — `AGENTS.md`, `skills/`, `agents/`,
`settings.json`, the sessions on files in `data/` — every file of the working directory read, the
built-in tools working there, for `SessionSpec.LOCAL_USER`. There are no stored agents: agents come
from code (`agent(…)`), the project and the home.

```java
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().model(config).agent(coder).build();
     SessionHandle session = runtime.openSession(SessionSpec.of(coder).inDirectory(project))) {
    System.out.println(session.ask("Fix the failing test."));
}
```

`ParallelSessionsDemo` and `ProjectDirectoryDemo` in `agents/demo/mc-agent-directory-demo` show both.

## A harness of one's own

A department that ships its own harness adds its parts on top, with the names and meaning of
`SessionRuntimeBuilder`: `agent(…)`, `tool(Tool…)`, `toolResolver(…)`, `skill(SkillDefinition…)`,
`skillDirectory(Path)`, `agentDirectory(Path)`, `plugin(Plugin…)`, `without(Class)`,
`setting(setting, value)`, `inputGuard(…)`, `outputGuard(…)`, `permissionRule(…)`,
`permissionMode(mode)`, `promptRenderer(…)`, `promptVariable(…)`. How they combine with what the
builder installs:

- **A tool** comes beside the built-in tools and wins a name it shares with one of them.
- **A skill** given in code comes beside the skills of the home and the project and wins a name it
  shares with one of theirs.
- **A plugin** is installed after the plugins of the home. To keep sessions elsewhere than on files it
  carries the files' name, `session-repository-file`, with an `implementation()` of its own, and the
  builder prefers it: `.preferPlugin("session-repository-file", "in-memory")`; agents or skills it
  contributes come below those of the files; what its `after` hook on `SessionHook.INSTRUCTIONS`
  adds stands ahead of the user's and the project's `AGENTS.md`. Such a hook is how house
  instructions reach every agent, the user's own included.
- **A setting** that says where the home's files are (the data directory, the user's instructions,
  skills, agents, settings) is refused: those follow `home(path)`.
- **`permissionMode(mode)`** holds for a tool neither the settings files nor `permissionRule(…)` decide.
- **A rule given in code** is weighed with the settings files' rules, the strongest holding: a
  `deny` or an `ask` given here holds against a file's `allow`.

There is no `mcpServer(…)`: the MCP client is a foreign library `mc-agent-session-directory-builder` does not bring. Nor
is there `builtInTools(…)` (every built-in tool is on), `approvalMemory(…)` ("allow for this session" is kept with the session), `skillResolver(…)`, `agentResolver(…)` or `registry(…)`. A program that needs
one of those puts its runtime together with `SessionRuntimeBuilder`.

MCP servers come in through `toolResolver(…)`: [MCP servers](./mcp.md#with-the-directory-builder).

`CompanyHarnessDemo` puts a company agent, a tool of its own, a skill, a rule and an audit plugin into
one builder chain:

```java
AgentDefinition companyCoder = AgentDefinition.of("company-coder", "gpt-6-luna")
        .withDescription("The company's coding agent.")
        .withInstructions("""
                You are the coding agent of ACME. House rules: look up every ticket a request names before
                you answer, never guess its state, and load a skill before doing what it is for.""")
        .withTools("look_up_ticket", "bash", "file_read", "file_list", "grep");

Path workingDirectory = Files.createTempDirectory("project");
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .home(Files.createTempDirectory("home"))
        .agent(companyCoder)
        // Beside the built-in tools.
        .tool(MethodTool.of(new TicketTracker()::lookUpTicket))
        .skill(SkillDefinition.of("customer-reply", "How we answer a customer about a ticket.", """
                Two sentences: the state of the ticket in plain words, then when the customer can expect
                the fix. Name the ticket key. No internal details."""))
        // Not offered at all: the harness runs no shell commands.
        .permissionRule(PermissionRule.deny("bash"))
        .plugin(Plugin.before(SessionHook.TOOL_CALL, invocation -> {
            System.out.printf("[audit] %s called %s with %s%n", invocation.context().session().userId().value(),
                    invocation.call().toolName(), invocation.call().arguments());
            return BeforeOutcome.proceed(invocation);
        }))
        .build();
     SessionHandle session = runtime.openSession(SessionSpec.of(companyCoder).inDirectory(workingDirectory))) {
    String question = "A customer asks about SUP-42. What do I tell them?";
    System.out.println("> " + question);
    System.out.println(session.ask(question));
}
```

## Settings files

With `SettingsFilePlugin` — `settingsFiles(userDirectory)` of `ManagementRuntimeBuilder`, always on
in `DirectorySessionRuntimeBuilder` and in the command-line tool `mc` (`mc-agent-command-app`) — two
`settings.json` files hold for a session: the user's `<home>/settings.json` and the project's
`<working directory>/.mindconnect/settings.json`. Every field is optional; a missing or empty file
says nothing, a malformed one or a field of the wrong type is an error naming the file and the
field. Read on every tool call, so an edit holds from the next one.

```json
{
  "model": "research-model",
  "temperature": 0.2,
  "maxOutputTokens": 4000,
  "reasoningEffort": "low",
  "permissions": {
    "allow": ["file_read", "grep"],
    "ask":   ["bash", "file_write"],
    "deny":  ["file_edit"]
  },
  "projects": {
    "/home/ada/src/shop": {"permissions": {"allow": ["bash"]}}
  }
}
```

- **The project's file may only narrow.** Its `permissions.ask` and `permissions.deny` apply (a
  `permissions.askEveryTime` list of a file from before @mc.version@ is read as `ask`); its `permissions.allow` and its model fields are ignored: a cloned
  repository must not be able to allow a tool or choose a model.
- A `*` in a name stands for any run of characters: `"allow": ["fs_*"]` lets every tool of the MCP
  server `fs` run unasked.
- The files' rules are weighed with every other rule, those given in code (`permissionRule(…)`)
  included: the strongest that covers a tool holds ([which calls ask](./approvals.md#which-calls-ask)). A file's
  `allow` therefore does not loosen a `deny` or an `ask` given in code.
- **"Allow for this session"** is kept with the session, as everywhere; it writes nothing into a file.
  Who wants a tool allowed for good in a project writes an `allow` rule into the user's file, under
  `projects` and the absolute working directory (`"projects": {"<dir>": {"permissions": {"allow": ["bash"]}}}`).
- **The model fields** of the user's file are the user's default, below the session's and the
  agent's. `DirectorySessionRuntimeBuilder.build()` refuses a `model` that none of the configs given to
  `model(LlmConfig...)` is called, naming the file.

### Hooks

The user's file may name shell commands to run around tool calls:

```json
{
  "hooks": {
    "preToolUse":  [{"tool": "bash", "command": "~/bin/check-command"}],
    "postToolUse": [{"tool": "file_*", "command": "npx prettier --write ."}]
  }
}
```

- `tool` is a tool's name, with `*` as in a permission rule; a hook without it is for every tool.
- The command runs through the shell (`sh -c`, `cmd /c` on Windows) in the session's working
  directory and reads the call as JSON on its input: `event`, `tool`, `arguments`, `sessionId`,
  `workingDirectory`, and for `postToolUse` the `result`. It has 60 seconds.
- A `preToolUse` command that ends with another exit code than 0 keeps the call from running; the
  model gets what the command printed as the call's error. It runs once the call may run — after an
  approval, not before the question.
- A `postToolUse` command that fails does not undo the call: what it printed is added to the result
  the model reads, so a linter's complaint reaches the agent.
- **Only the user's file counts.** The `hooks` of a project's `settings.json` are not read: a cloned
  repository must not be able to run a command by being opened.

The user's agents in `<home>/agents/<name>.md` (the format of a project's `.mindconnect/agents`) are
offered to every agent as sub-agents, their tools cut from the caller's; `mc session open --agent NAME`
finds them too, after the project's agent of that name.

`CompanyPolicyDemo` shows company rules a developer's `settings.json` cannot loosen. The command-line
tool `mc` runs the same set-up from a shell, one command per call: [CLI and `mc`](./cli.md).
