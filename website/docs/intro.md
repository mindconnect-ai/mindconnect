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
| Management | `ManagementRuntimeBuilder` | users, namespaces, stored agents and skills, a tool registry, on files; `runtime.in(scope)` (or `current()` in a web request) is a `ScopedManagement` whose sessions come as a `ManagedSessionHandle` |
| Spring Boot | `mc-agent-starter-session` | the management runtime as beans (`ManagementRuntime`, `ScopedManagement`), configured by `mindconnect.*` properties |

[Which entry point when](./agents/entry-points.md) explains the choice;
[Modules](./agents/modules.md) lists the dependency each takes.
[The levels compared](./agents/levels.md) lists what each level can do and what the next one adds,
and the bare agent loop beneath the sessions for whoever needs only that.

## A first session

Import the BOM and add the bundle for an agent in a Java program:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-bom</artifactId>
            <version>@mc.version@</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-bundle</artifactId>
        <type>pom</type>
    </dependency>
</dependencies>
```

A session with one tool made from a Java method, from `SessionDemo` in
`agents/demo/mc-agent-session-demo`. With `OPENAI_API_KEY` set, the second
question leans on the first, because the session keeps the conversation:

```java
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

public final class SessionDemo {

    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod(name = "in_stock", description = "How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) {
        AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Knows the warehouse.")
            .withInstructions("You answer questions about the warehouse in one sentence. Use the tools.")
            .withTools("in_stock");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
            .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
            .tool(MethodTool.of(new Warehouse()::inStock))
            .build();
             SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
            System.out.println(session.ask("How many chairs and desks are in stock?"));
            System.out.println(session.ask("And how many of both together?"));
        }
    }
}
```

`openSession` hands out a `SessionHandle`: the session held by the program, asked without naming it
each time; closing the runtime closes it. For a host that works by session id the runtime also hands
out a `SessionService` and a `TurnService`
([containers and services](./agents/levels.md#containers-and-services)).

With many users, `ManagementRuntimeBuilder` keeps users, namespaces and stored agents. A program works
in one namespace for one user through `runtime.in(scope)`, a web request through `runtime.current()`;
the session opened there is a `ManagedSessionHandle`, which keeps that scope (`NamespaceDemo` in
`agents/demo/mc-agent-management-demo`):

```java
try (ManagedSessionHandle session = runtime.in(Scope.of(new Namespace("acme"), anna)).openSession("assistant")) {
    System.out.println(session.ask("Who do you work for, and what do you make?"));
}
```

In Spring Boot the starter offers the same runtime as the beans `ManagementRuntime` and
`ScopedManagement` ([Spring starter](./agents/spring-starter.md)).
[Getting started](./agents/getting-started.md) walks through the levels and runs the Admin UI.

## What makes it different

- **Approvals are a rule set.** A tool that changes something asks before it
  runs unless a rule allows it. Rules come from code, from a user's and a
  project's `settings.json` and from a company's own source; of all rules that
  cover a tool the strongest holds — deny, then ask, then allow — so a
  developer's `allow` cannot loosen a company's `deny`.
- **A waiting turn survives a restart** when both the sessions and the turns'
  queue are kept: `SessionRuntimeBuilder` with `dataDirectory(path)` and
  `plugin(new FileTaskQueuePlugin())` (`RestartDemo`), `ManagementRuntimeBuilder`
  on files (it installs both; one process per data directory), or Spring Boot
  with `mindconnect.task-queue.persistence=file` or `postgres` beside sessions
  on files or in Postgres. A new runtime over the same data finds the turn that
  waits for an approval and finishes it. The queue is in memory unless you
  choose one of these, and so is the queue of `DirectorySessionRuntimeBuilder`.
  See [Persistence](./agents/persistence.md) and
  [What is kept and what is cleaned up](./agents/retention.md).
- **A runtime configured by directories.** `DirectorySessionRuntimeBuilder`
  reads `AGENTS.md`, skills, agents and `settings.json` from a home directory
  and from each project's `.mindconnect/`; the project may only narrow the
  permissions. The [`mc` command](./agents/cli.md) runs the same set-up from a
  shell, one command per call.

## Where to go next

- [Getting started](./agents/getting-started.md)
- [Embedding the runtime](./agents/embedding.md) · [Spring starter](./agents/spring-starter.md)
- [Sub-agents](./agents/sub-agents.md) · [Skills](./agents/skills.md) · [Memory](./agents/memory.md)
- [CLI and `mc`](./agents/cli.md) · [REST API](./agents/rest-api.md) · [Admin UI](./agents/admin-ui/index.md)
- [How it compares](./agents/how-it-compares.md) · [Migrating from 0.8.4](./agents/migration-from-0.8.4.md)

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
