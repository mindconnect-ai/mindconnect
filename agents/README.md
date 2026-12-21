<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="../.github/assets/logo-dark.svg">
    <img alt="Mindconnect" src="../.github/assets/logo-light.svg" width="160">
  </picture>
</p>

<h1 align="center">agents</h1>

A runtime for **meta-assistants**: an agent that can call other agents.
Each agent is *system prompt + model + tools* with its own session,
memory and message history. A main agent decomposes a task and hands
sub-tasks to specialized sub-agents — for parallelism, specialization,
and a smaller main context.

The levels below are plain Java and usable on their own; the area builds on the
other areas of this repository — the task queue, the LLM gateway, the file store,
workflows — and its screens on the published semantic-ui artifacts.

![System overview](doc/images/system-overview.svg)

## How sub-agents work

The model picks a sub-agent through a tool call
(`run_agent("web-researcher", "Research Qdrant")`). The sub-agent runs in
its **own session** — own prompt, tools and model — does its work, and
returns the result. Sub-agents can call sub-agents recursively. What a
sub-agent's tool asks a person reaches the session that called it.

![Sub-agent recursion](doc/images/sub-agent-recursion.svg)

## Example: the research-lead flow

A `research-lead` agent decomposes a question, spawns `web-researcher`
sub-agents in parallel, has a `verifier` check the findings, and answers
with one cited report.

![Research-lead flow](doc/images/research-lead-flow.svg)

Here it is running end to end — plan, parallel sub-agents, verify, and
the finished report:

![Sub-agents running](doc/images/sub-agents-flow.webp)

## Modules

A program needs none of the modules below by name: it imports the BOM
`mc-bom` and adds one entry bundle per use case — `mc-agent-bundle` (an agent
in a Java program: loop, sessions, model, built-in tools, stores on files),
`mc-agent-management-bundle` (several users and namespaces, without Spring),
`mc-agent-starter-bundle` (Spring Boot) — and `mc-agent-mcp-bundle` for MCP
servers, `mc-agent-postgres-bundle` for the stores in Postgres without Spring. The demos under `demo/` are built that way. Every module, one line
each with the foreign libraries it brings:
[website/docs/agents/modules.md](../website/docs/agents/modules.md).

The modules lie in one directory per level:

| Directory | What lives there | Where to start |
|-----------|------------------|----------------|
| `shared/` | The ids, the scope and their JSON form | `mc-agent-domain`, `mc-agent-scope` |
| `loop/` | The agent loop on its own: rounds of model calls and tool calls, no storage | `mc-agent-loop-builder` (`AgentLoopBuilder`) |
| `session/` | Sessions around the loop: the runtime API, turns on the task queue, session stores, the capabilities as plugins | `mc-agent-session-builder` (`SessionRuntimeBuilder` → `SessionRuntime`, which hands out `SessionService` and `TurnService`) |
| `tools/` | The tool SPI (`core/mc-agent-tool-api`) and the tools: built-in in `core/`, mail and calendar in `office/`, MCP servers in `mcp/`, knowledge in `vector/` | `mc-agent-tools-builtin`, `mc-agent-tools-web` |
| `vectorstore/` | The embedding index the knowledge tools and uploaded files are indexed in, on files or on pgvector | `mc-vector-store` |
| `management/` | The product core without Spring: stored agents and sessions, skills, migration, users, namespaces, credentials, extensions, the registry | `mc-agent-management-builder` (`ManagementRuntimeBuilder`) |
| `platform/` | Delivery: the protocol and `mc` (`mc-agent-command-app`) in plain Java; under `platform/spring/` the starters, the REST and screen libraries, security and the applications; under `platform/quarkus/` the Admin UI on Quarkus | `mc-agent-command-app`, `mc-agent-starter-session` |
| `demo/` | Runnable examples, not published | |

The loop knows no session and no management, the session and the tools know no
management, and nothing outside `platform/` knows the platform. Spring lives in
`platform/spring/` and nowhere else under `agents/`, Quarkus in `platform/quarkus/`. The rules are held on the
POMs (`LevelDependencyTest`) and on the bytecode (`AgentsArchitectureTest`); their
lists of exceptions are empty, and the demos are left out.

A module's adapters lie beside it: `-api` holds interfaces and values only,
`-file` keeps the data on files, `-pg` on Postgres. The default stores are on
files and need no database; a `-pg` module is a drop-in for its `-file` sibling.
To run an app on Postgres, set three variables (the `start.sh` scripts read
them from `mc.env`) — the tables are created on start, no migration tool:

```bash
MC_PERSISTENCE=postgres            # default: file
MC_POSTGRES_URL=jdbc:postgresql://localhost:5432/mindconnect
MC_POSTGRES_USER=mindconnect
MC_POSTGRES_PASSWORD=…
```

Embedding without Spring: `SessionRuntimeBuilder` of `mc-agent-session-builder` with the Postgres store plugins (see `website/docs/agents/architecture.md` and `website/docs/agents/persistence/`).

A registry is a GitHub repository with an index (`registry.json`) from which an
operator imports LLM configs, agents, workflows and packages, each entry a
decision a person makes: [website/docs/agents/registry.md](../website/docs/agents/registry.md),
worked example: [`doc/registry-example/`](doc/registry-example/).

Decisions: [doc/decisions](../doc/decisions/) (typed ids: 0001).

## Skills

A skill is know-how written down once — how a report is formatted here, what a
release involves — and loaded when it is needed. Only name and description sit
in the system prompt, a line each; the instructions arrive when the model calls
the `skill` tool for that name. Ten skills cost ten lines until one is used.

They come from three places, read fresh every round: the ones this installation
stores (admin UI, `/api/skills`), a user's own `SKILL.md` files, and a project's
in `.mindconnect/skills/` under the session's working directory — the more
specific source winning by name. An agent switches them on and may name the
ones it gets; naming none leaves it every skill there is.

```markdown
---
name: weekly-report
description: Use when writing the weekly status report for a customer
tools: file_read, vector_search
---
1. Read last week's report under `reports/`.
2. Start from `template.md` in this skill's directory.
```

## Memory

Within a chat, the agent's memory strategy decides what of the conversation
the model sees: the full history, a window, or summaries of older turns
(the `memory` object in the agent's metadata, `MemoryPlugin.MEMORY`; agent files of the flat
shape still call it `memoryConfig`, see [memory](../website/docs/agents/memory.md)).

Across chats, an agent remembers the user through **user memory**: small
entries per user and namespace — who they are, how they want things done,
ongoing projects, where to find things. An agent that has the `memory_write`
tool keeps it current itself; one with only `memory_read` reads it. The
names and one-line descriptions of the entries stand in the system prompt
of every round, the content is read on demand. `default-chat` has all three
tools (`memory_read`, `memory_write`, `memory_delete`). Entries live in `mc_user_memory` (Postgres) or as Markdown files
under `<data>/<namespace>/memory/<user>/` (file persistence).

An agent can also keep a memory of its own about each user — a secretary's
travel preferences, say — that no other agent sees: set `scope` to `agent` on
its memory tools' bindings (`both` gives it the shared memory as well, and
the model says with each write which one). Users see and delete their
entries on the profile's **Memory** tab and through `/api/memories`; admins
see everybody's in the namespace under **Data → Memory**, and what one agent
keeps about its users on the **Memory** tab of its page.

Episodic memory — condensed past chats found by similarity — is not built
yet.

![Episodic memory](doc/images/episodic-memory.svg)

## Build & run

```bash
# Build the agents sub-tree
mvn -f agents/pom.xml clean install -DskipTests

# Start the agent server
mvn -f agents/platform/spring/mc-agent-api-app/pom.xml spring-boot:run

# Start the CLI (runs the agent runtime in its own process)
mvn -f agents/platform/spring/mc-agent-cli/pom.xml spring-boot:run
```

More diagrams live in [`doc/`](doc/).
