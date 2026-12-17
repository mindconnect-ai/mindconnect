<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset=".github/assets/logo-dark.svg">
    <img alt="Mindconnect" src=".github/assets/logo-light.svg" width="200">
  </picture>
</p>

<h1 align="center">Mindconnect</h1>

[![Build](https://github.com/mindconnect-ai/mindconnect/actions/workflows/build.yml/badge.svg)](https://github.com/mindconnect-ai/mindconnect/actions/workflows/build.yml)
[![Docs](https://img.shields.io/badge/Docs-mindconnect--ai.github.io-blue.svg)](https://mindconnect-ai.github.io/mindconnect/)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)
[![PRs welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](CONTRIBUTING.md)

**An agent SDK for Java — the ideas of Claude Code as a Java library.** An
agent runs turns against a model, calls tools, asks a person before a tool
changes something, hands work to sub-agents, and keeps its sessions — in your
own Java program, without a separate agent server. Mindconnect is an
independent open-source project and not affiliated with Anthropic.

**For** Java developers who want agents inside their application: a coding or
operations assistant, an agent behind a REST API, a multi-user assistant in a
Spring Boot service. Java 21, plain Java at the core, Spring Boot optional,
Apache 2.0.

**Enter at the level you need** — each builds on the one before:

| Level | Builder | You get |
|-------|---------|---------|
| Sessions | `SessionRuntimeBuilder` | `runtime.openSession(spec)` hands out a `SessionHandle` to ask, stream and answer in; stored sessions, a queue of turns, plugins with hooks, sub-agents in sessions of their own |
| Directories | `DirectorySessionRuntimeBuilder` | the same, set up from a home like `~/.mindconnect` and the project directory: `AGENTS.md`, skills, agents and `settings.json` read from files |
| Management | `ManagementRuntimeBuilder` | users, namespaces, stored agents and skills, a tool registry, on files; `runtime.in(scope)` is a `ManagementRuntime` for that scope (in a web request the runtime itself works in the request's scope), whose sessions come as a `ManagedSessionHandle` |
| Spring Boot | `mc-agent-starter-session` | the management runtime as a bean (`LocalManagementRuntime`, a `ManagementRuntime`) beside its `PluginRegistry`, configured by `mindconnect.*` properties |

A bare agent loop without sessions is there too, for whoever needs only that:
see [capabilities by level](https://mindconnect-ai.github.io/mindconnect/agents/capabilities).

[Choose your level](https://mindconnect-ai.github.io/mindconnect/agents/choose-your-level)
explains the choice.

## Quickstart: a first session

Add the BOM and the bundle for an agent in a Java program:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-bom</artifactId>
            <version>0.9.0</version>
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

Then a session with one tool made from a Java method
([`SessionDemo`](agents/demo/mc-agent-session-demo/src/main/java/ai/mindconnect/demo/session/SessionDemo.java)).
Set `OPENAI_API_KEY` and run it; the second question leans on the first,
because the session keeps the conversation:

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

Any provider of `StandardLlmModelProvider` works the same way (Anthropic,
Gemini, Azure OpenAI, Mistral, Ollama, LM Studio, …). From a checkout:
`mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SessionDemo`.
The runtime is a container: `openSession` hands out a `SessionHandle` on one
session, and for a host that works by session id it hands out the
`SessionService` and the `TurnService`; closing it closes them all. More in the [Quickstart](https://mindconnect-ai.github.io/mindconnect/agents/quickstart)
and the [demo index](agents/demo/README.md).

## What makes it different

- **Approvals are a rule set.** A tool that changes something says so, and
  asks before it runs unless a rule allows it. Rules come from code, from a
  user's and a project's `settings.json`, and from a company's own source;
  of all rules that cover a tool the strongest holds — deny, then ask, then
  allow — so a developer's `allow` cannot loosen a company's `deny`
  ([`CompanyPolicyDemo`](agents/demo/mc-agent-directory-demo/src/main/java/ai/mindconnect/demo/directory/CompanyPolicyDemo.java)).
- **A waiting turn survives a restart** — when both the sessions and the
  turns' queue are kept: `SessionRuntimeBuilder` with `dataDirectory(path)` and
  `plugin(new FileTaskQueuePlugin())` and `task-queue.persistence=file`
  ([`RestartDemo`](agents/demo/mc-agent-session-demo/src/main/java/ai/mindconnect/demo/session/RestartDemo.java)),
  `ManagementRuntimeBuilder` on files with `task-queue.persistence=file`, or Spring Boot with
  `mindconnect.task-queue.persistence=file` or `postgres` beside sessions on
  files or in Postgres. A new runtime over the same data finds the turn that
  waits for an approval and finishes it; on files, one process per data
  directory, and a turn that was in the middle of a model call when the
  process stopped is failed. The queue is in memory unless you choose one of
  these, and so is the queue of `DirectorySessionRuntimeBuilder`.
- **A runtime configured by directories.** `DirectorySessionRuntimeBuilder`
  reads `AGENTS.md`, skills (`SKILL.md`), agents and `settings.json` from a
  home directory and from each project's `.mindconnect/`; the project may only
  narrow the permissions. The `mc` command runs the same set-up from a shell,
  one command per call.

## Run the apps

Requirements: Java 21, Maven 3.9+.

```bash
mvn clean install -DskipTests                                                   # everything
mvn -f agents/platform/spring/mc-agent-admin-ui-app/pom.xml spring-boot:run      # Admin UI, port 9090
mvn -f agents/platform/spring/mc-agent-api-app/pom.xml spring-boot:run           # REST + SSE
mvn -f agents/platform/spring/mc-agent-cli/pom.xml spring-boot:run               # interactive CLI
```

The Admin UI needs `MINDCONNECT_ENCRYPTION_SECRET_KEY` (16, 24 or 32
characters). See each area's README for its servers, demos and tests.

## Where to go next

- [Quickstart](https://mindconnect-ai.github.io/mindconnect/agents/quickstart) — a first session; [Tour of the use cases](https://mindconnect-ai.github.io/mindconnect/agents/tour); [Run the Admin UI](https://mindconnect-ai.github.io/mindconnect/agents/run-admin-ui)
- [Choose your level](https://mindconnect-ai.github.io/mindconnect/agents/choose-your-level), [Capabilities by level](https://mindconnect-ai.github.io/mindconnect/agents/capabilities) and [Modules](https://mindconnect-ai.github.io/mindconnect/agents/modules)
- [Architecture](https://mindconnect-ai.github.io/mindconnect/agents/architecture), [Many users and namespaces](https://mindconnect-ai.github.io/mindconnect/agents/many-users) and [Spring Boot](https://mindconnect-ai.github.io/mindconnect/agents/spring-starter)
- [Sub-agents](https://mindconnect-ai.github.io/mindconnect/agents/sub-agents), [Skills](https://mindconnect-ai.github.io/mindconnect/agents/skills), [Persistence](https://mindconnect-ai.github.io/mindconnect/agents/persistence), [What is kept and what is cleaned up](https://mindconnect-ai.github.io/mindconnect/agents/persistence/retention)
- [CLI and `mc`](https://mindconnect-ai.github.io/mindconnect/agents/cli), [REST API](https://mindconnect-ai.github.io/mindconnect/agents/rest-api)
- [How it compares](https://mindconnect-ai.github.io/mindconnect/agents/how-it-compares) to LangChain4j, Spring AI and Google ADK
- Upgrading: [Migrating from 0.8.4](https://mindconnect-ai.github.io/mindconnect/agents/migration-from-0.8.4)

## The monorepo

The agent runtime builds on areas that are usable on their own:

| Area | What it is | README |
|------|------------|--------|
| [agents/](agents/) | the agent runtime: loop, sessions, management, tools, Spring starters, REST API, Admin UI, CLI, `mc` | [agents/README.md](agents/README.md) |
| [llm/](llm/) | the LLM gateway: a model by the name of its config, and managing those configs | [llm/README.md](llm/README.md) |
| [taskqueue/](taskqueue/) | a dependency-free task queue: virtual-thread workers, suspend/resume, retries, cron, optional Postgres store | [taskqueue/README.md](taskqueue/README.md) |
| [workflow/](workflow/) | a small workflow engine, embeddable as a library: typed steps, scoped variables, script steps, admin UI | [workflow/README.md](workflow/README.md) |
| [conversation/](conversation/) | conversations between people and bots, on the own chat page or in a channel | [conversation/README.md](conversation/README.md) |
| [filestore/](filestore/) | uploaded files addressed by id | [filestore/README.md](filestore/README.md) |
| [common/](common/) | dependency-light shared libraries: domain primitives, JSON-Schema subset, files, MiniScript, plugins | [common/README.md](common/README.md) |

The server-driven UI framework of the admin UIs lives in its own repository,
[mc-semantic-ui](https://github.com/mindconnect-ai/mc-semantic-ui).

## License

Licensed under the **[Apache License 2.0](LICENSE)** — free to use, modify
and distribute, including commercially. Please keep the [`NOTICE`](NOTICE)
file intact; if you build on it, a link back to this repository is
appreciated.

## Adopters & consulting

Using Mindconnect? Add yourself to **[ADOPTERS.md](ADOPTERS.md)** via a pull
request — optional, but it helps the project and gives you a public
reference. For integration help, custom development or support, the
maintainer offers consulting; reach out via
[Discussions](https://github.com/mindconnect-ai/mindconnect/discussions).

## Support the project

Mindconnect is free and Apache-2.0 licensed, built and maintained in the
open. If it's useful to you, you can support continued development:

- ☕ **[Ko-fi](https://ko-fi.com/beisdog)** — buy me a coffee

Sponsoring is entirely optional and grants no extra rights over the
Apache-2.0 license — it just keeps the work going.
