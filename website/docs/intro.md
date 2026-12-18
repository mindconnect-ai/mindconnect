---
slug: /
title: Mindconnect
sidebar_position: 1
---

# Mindconnect

**An agent SDK for Java — the ideas of Claude Code as a Java library.** An
agent runs turns against a model, calls tools, asks a person before a tool
changes something, hands work to sub-agents and keeps its sessions — inside
your own Java program. Mindconnect is an independent open-source project and
not affiliated with Anthropic.

It is for Java developers who want agents in their application: a coding or
operations assistant, an agent behind a REST API, a multi-user assistant in a
Spring Boot service. Java 21, plain Java at the core, Spring Boot optional,
Apache 2.0.

## Enter at your level

Each level builds on the one before; take the first that does what you need.

| Level | Builder | You get |
|-------|---------|---------|
| Sessions | `SessionRuntimeBuilder` | `runtime.openSession(spec)` hands out a `SessionHandle` to ask, stream and answer in; stored sessions, a queue of turns, plugins with hooks, sub-agents in sessions of their own |
| Directories | `DirectorySessionRuntimeBuilder` | the same, set up from a home like `~/.mindconnect` and the project directory: `AGENTS.md`, skills, agents and `settings.json` read from files |
| Management | `ManagementRuntimeBuilder` | users, namespaces, stored agents and skills, a tool registry, on files; its services act for the calling thread's scope, `runtime.in(scope)` for one fixed scope, and its sessions come as a `ManagedSessionHandle` |
| Spring Boot | `mc-agent-starter-session` | the management runtime as a bean (`LocalManagementRuntime`, also injected as `ManagementRuntime`), configured by `mindconnect.*` properties |

[Choose your level](./agents/choose-your-level.md) explains the choice;
[Modules](./agents/modules.md) lists the dependency each takes, and
[Capabilities by level](./agents/capabilities.md) what each level can do.

## Start here

- **[Quickstart](./agents/quickstart.md)** — an agent with one tool in a session, in five minutes.
- **[Tour of the use cases](./agents/tour.md)** — tools, streaming, images, MCP, knowledge, approvals,
  sub-agents, skills, many users and Spring Boot, each in a few lines from its demo.
- **[Run the Admin UI](./agents/run-admin-ui.md)** — the visual console, without writing code.

## What makes it different

- **Approvals are a rule set.** A tool that changes something asks before it
  runs unless a rule allows it. Rules come from code, from a user's and a
  project's `settings.json` and from a company's own source; of all rules that
  cover a tool the strongest holds — deny, then ask, then allow — so a
  developer's `allow` cannot loosen a company's `deny`.
- **A waiting turn survives a restart** when both the sessions and the turns'
  queue are kept: `SessionRuntimeBuilder` with `dataDirectory(path)` and
  `plugin(new FileTaskQueuePlugin())` and `task-queue.persistence=file` (`RestartDemo`), `ManagementRuntimeBuilder`
  on files with `task-queue.persistence=file` (one process per data directory), or Spring Boot
  with `mindconnect.task-queue.persistence=file` or `postgres` beside sessions
  on files or in Postgres. A new runtime over the same data finds the turn that
  waits for an approval and finishes it. The queue is in memory unless you
  choose one of these, and so is the queue of `DirectorySessionRuntimeBuilder`.
  See [Persistence](./agents/persistence/index.md) and
  [What is kept and what is cleaned up](./agents/persistence/retention.md).
- **A runtime configured by directories.** `DirectorySessionRuntimeBuilder`
  reads `AGENTS.md`, skills, agents and `settings.json` from a home directory
  and from each project's `.mindconnect/`; the project may only narrow the
  permissions. The [`mc` command](./agents/cli.md) runs the same set-up from a
  shell, one command per call.

## Where to go next

- **Build agents:** [Tools](./agents/tools.md) · [Streaming](./agents/streaming.md) ·
  [Approvals](./agents/approvals.md) · [Sub-agents](./agents/sub-agents.md) ·
  [Skills](./agents/skills.md) · [Knowledge](./agents/knowledge.md) · [MCP servers](./agents/mcp.md)
- **Multi-user and applications:** [Many users and namespaces](./agents/many-users.md) ·
  [Spring Boot](./agents/spring-starter.md) · [Coding harness](./agents/coding-harness.md)
- **Apps:** [CLI and `mc`](./agents/cli.md) · [REST API](./agents/rest-api.md) · [Admin UI](./agents/admin-ui/index.md)
- **Concepts:** [Architecture](./agents/architecture.md) · [How it compares](./agents/how-it-compares.md) ·
  [Upgrading from 0.8.4](./agents/migration-from-0.8.4.md)

## The other areas

The agent runtime builds on areas that are usable on their own:

| Area | What it is |
|------|------------|
| [Task queue](./taskqueue/overview.md) | dependency-free task queue: virtual-thread workers, suspend/resume, retries, cron, optional Postgres store |
| [Workflow](./workflow/overview.md) | small workflow engine, embeddable as a library: typed steps, scoped variables, script steps, admin UI |
| [LLM gateway](./agents/llm-gateway.md) | a model by the name of its config, and managing those configs |
| Conversation, file store, common | conversations between people and bots; uploaded files by id; shared libraries |
| [Semantic UI](https://mindconnect-ai.github.io/mc-semantic-ui/) | the server-driven UI framework of the admin UIs, [its own project](https://github.com/mindconnect-ai/mc-semantic-ui) |

- [Source on GitHub](https://github.com/mindconnect-ai/mindconnect) · [Discussions](https://github.com/mindconnect-ai/mindconnect/discussions) · [Support the project](https://ko-fi.com/beisdog)
