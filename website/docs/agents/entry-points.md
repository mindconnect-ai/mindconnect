---
title: Which entry point when
description: The ways into the agent runtime — loop, sessions, directories, management, Spring starter, mc and the CLI — and the one dependency each takes.
---

# Which entry point when

The runtime has one entry point per level. Each level adds to the one below it,
so take the lowest one that does what you need: a lower level carries fewer
parts and fewer files. Each builder is made with `new`, and `build()` returns
the port you then hold — a container that hands out the services the work is
done on ([containers and services](./levels.md#containers-and-services)).

| I want … | Take | What it adds over the row below | Depend on |
|----------|------|---------------------------------|-----------|
| a chat in a terminal, with the agents of the installation | the interactive CLI `mc-agent-cli` ([CLI](./cli.md)) | a Spring Boot application around the starter: agent and session pickers, slash commands; no code of mine | nothing: run it |
| agents from shell scripts, one command per call | `mc`, `mc-agent-command-app` ([`mc`](./cli.md#mc-the-runtime-as-a-shell-command)) | a command per process on `ManagementRuntimeBuilder` with its file stores and a home like `DirectorySessionRuntimeBuilder`'s; a turn that waits for an answer survives the process | nothing: run it |
| agents in my Spring Boot application | the Spring starter | beans instead of a builder: the `ManagementRuntime` and its `ScopedManagement` for the calling thread's scope, `SessionService` and `TurnService`, the management API and the repositories, configured by `mindconnect.*` properties; stores on files, in Postgres or in memory | `mc-agent-starter-bundle` |
| one installation for several users and namespaces, without Spring | `ManagementRuntimeBuilder` | users, namespaces, stored agents and skills, the tools each user keeps in their account, the tool registry, the management API, migrations of the stored data; on files under a data directory | `mc-agent-management-bundle` (MCP servers: add `mc-agent-mcp-bundle`) |
| a coding harness on a home directory, for one person on one machine | `DirectorySessionRuntimeBuilder` (`mc-agent-session-directory-builder`) | the home (`~/.mindconnect`): the user's `AGENTS.md`, skills, agents and `settings.json`, and the same files of the project a session works in; every built-in tool on; the sessions on files | `mc-agent-bundle` and `mc-agent-session-directory-builder` |
| conversations the runtime keeps, with a queue, hooks and sub-agents | `SessionRuntimeBuilder` | stored sessions (in memory, or on files with `dataDirectory(...)`), a queue of turns (follow-ups, steering, turns that wait days for an approval), plugins with hooks, guards, sub-agents in sessions of their own, listeners to a turn's or a session's events | `mc-agent-bundle` |
| one agent turn in my program, and I keep the conversation | `AgentLoopBuilder` | the loop itself: the model, tools, skills, sub-agents and permission rules; a turn that stops for an approval or a question and is resumed; the program holds the conversation in a `TurnJournal` | `mc-agent-bundle` |

What each level can do, capability by capability, is on [The levels compared](./levels.md).

The bundles are entry points of the BOM `mc-bom`, declared with
`<type>pom</type>`; [Modules](./modules.md#dependencies--one-per-use-case)
lists what each brings. A server with a REST API and the Admin UI are
applications on the starter: see [REST API](./rest-api.md) and
[Admin UI](./admin-ui/index.md).

## How to tell

- **Who keeps the conversation?** The program: the loop. The runtime: every
  row above it.
- **Whose files count?** None but what the program hands over: sessions. A
  person's home and project, like a coding agent's: the directory builder. An
  installation's data directory, with users: management.
- **Builder or beans?** A builder in a plain Java program; the starter in a
  Spring Boot application, where the same parts are beans and properties: `Tool`, `@ToolMethod`,
  `PermissionRule`, `SkillDefinition` and `AgentDefinition` (a sub-agent) beans, `Plugin` beans, and
  the models under `mindconnect.llm.configs` in `application.yaml`
  ([the same runtime in Spring Boot](./embedding.md#the-same-runtime-in-spring-boot)).
- **Code or no code?** The CLI and `mc` are programs to run, not libraries.

## Demos

Each entry point has demos: one class with a `main`, readable in a minute.
[The demo index](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo)
sorts them by the question they answer — "I embed agents in my application",
"I build a coding harness for my team" and "I operate a server".
