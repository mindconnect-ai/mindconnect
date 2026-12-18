---
title: On files
description: The default store — what lies where under the data directory, how the turns outlive the process, and what a restart keeps.
---

# On files

Demos: `SessionPersistenceDemoTest` in `agents/demo/mc-agent-settings-demo`; `RestartDemo` for a
turn that outlives the process.

Files are the default: with nothing set, every store writes plain JSON under one directory
(`dataDirectory(path)` in code, `mindconnect.data.base-dir`, default `data/`, in Spring). No
database, no migrations to run by hand — the runtime boots and persists with nothing but a writable
folder, which suits local development, command-line tools and single-node installations. How to
pick another store is on [Choosing where data is stored](./index.md).

## The data directory

Below the data directory there is one folder per namespace — a default installation's data lives
under `data/local/`, a namespace `acme` under `data/acme/` — and beside them what the whole
installation shares. The whole tree, as the file stores write it:

```
<data dir>/
  system/                                  per installation: shared by every namespace
    namespaces/<namespace>.json            the namespaces themselves
    users/<user>.json                      users
    preferences/<user>/<scope>.json        a user's preferences
    api-tokens/<token id>.json             API tokens
    user-tools/<id>.json                   a user's own tool bindings
    notifications/<id>.json                a user's notifications
    connections/<id>.json                  the accounts users attached
    oauth-providers/<id>.json              OAuth app registrations
    extension-brands/<brand>/<id>.json     which extensions a brand switched on or off
  task-queue/                              the turns' task queue (task-queue.persistence=file), below
  code-exec/                               scratch directories of code_execute
  tools/                                   tools.base-dir in the server profile (see below)

  <namespace>/                             per namespace
    managed-agents/<agent id>.json         stored agents
    system/skills/                         stored skills
    system/llm-configs/, llm-prices/       LLM configs (credentials encrypted) and prices
    system/mcp-servers/<id>.json           registered MCP servers
    system/mcp-schema-cache/<id>.json      the tool lists read from MCP servers
    system/registries/<id>.json            the configured registries
    system/extensions/<id>.json            which extensions the namespace switched on or off
    system/tool-settings.json              the tool settings, one document
    system/installed-seeds.json            which initial data the namespace had
    system/migrations/<id>.json            the migration log
    sessions/<session id>/                 a session: runtime-session.json, steering.json,
                                           messages/, todos.json
    conversations/<session id>/traces/     the LLM call traces, per turn
    memory/<user>/                         what agents remember about a user
    workflows/, workflows/instances/       workflow definitions and suspended runs
    files/<file id>/                       uploads (file-store.persistence=file), each with meta.json
    vector-stores/templates/, instances/,  the vector stores' registry
      members/, indexes/
    embeddings/                            the embedding index on files
    embeddings-chat-uploads/               the index of the files attached to chats
    home/<user>/sessions/<session id>/     a user's home and each session's own directory,
                                           with its uploads/
    tools/                                 where a tool call without a working directory works
```

Every folder a store opens (`system/` and each namespace) holds a `.mc-partition.lock`, held while
the process runs. `system` is one of the [reserved names](#the-data-directory), so no namespace can take that folder.

What a setting moves elsewhere:

- `mindconnect.data.base-dir` — the whole tree.
- `mindconnect.users.home` — the users' homes, a path with `{user}`; unset, they are
  `<data dir>/<namespace>/home/<user>`.
- `mindconnect.tools.working-dir-root` — the tree sessions may work in; unset, each user's home. It
  moves no stored data.
- `mindconnect.tools.base-dir` — where a tool works when a session has no working directory, and
  where uploads into a vector store are spooled (`vector-store-uploads/<store>` below it). The
  default is the account's home; the `server` profile sets `<data dir>/tools`.
- `mindconnect.tools.namespace-confined` — on, a call without a working directory works in
  `<data dir>/<namespace>/tools` instead of `tools.base-dir`.
- `mindconnect.persistence.<store>.kind` — one store in Postgres or in memory; its folder is then
  not written ([Choosing where data is stored](./index.md)).

All of them are on [Environment variables](../environment-variables.md#runtime-configuration-spring-properties).

In Spring the `mc-agent-starter-file` starter keeps the installation-wide stores under
`<data dir>/system/`. The LLM-config store is wrapped in an `EncryptingLlmConfigRepository` when
an encryption key is set.

Because those folders lie beside the namespaces', no namespace may be created with their names:
`system`, `task-queue`, `code-exec` (the sandbox of `code_execute`), `tools` (where the `server`
profile's tools work outside a chat), `home` (where installations put their users' homes), and the
URL prefixes `ns`, `api`, `admin` and `v1` (`NamespaceService.RESERVED`). A namespace stored under
one of them before it was reserved still loads.

Every store asks the current scope on every call which namespace to work in, and resolves that
namespace's folder; nothing above the stores names a namespace. See
[How persistence works](./how-it-works.md#one-adapter-many-namespaces).

Every file is written to a temporary file beside it and moved into place, so a crash in the middle
of a write leaves the previous version whole. The stores keep their state in memory and write
through, which is right only for **one process per data directory**.

## Turns on files

The sessions and their messages are not all a restart has to find: what a call asks and what it is
answered are messages of the session, but the turn that waits for the answer, or is queued behind
another, lives in the task queue, and the queue keeps its tasks in memory unless `task-queue.persistence` is
set; `file` or `postgres` make waiting turns outlive the process. `FileTaskQueuePlugin` (module
`mc-agent-session-taskqueue-file`) is the plugin for `file`: beside the sessions on files, it provides a queue over `mc-task-queue-file`'s stores under the
same data directory. `RestartDemo` in `agents/demo/mc-agent-session-demo` builds its runtime that way:

```java
private static SessionRuntime runtimeOver(Path dataDirectory) {
    return new SessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
            .withApiKey(System.getenv("OPENAI_API_KEY")))
        .tool(Tool.of("deploy", "Deploys a version of the application to an environment.", Schema.object()
                .prop("version", Schema.string().description("The version, such as 1.2"))
                .prop("environment", Schema.string().description("staging or production"))
                .require("version", "environment"),
            arguments -> "Deployed " + arguments.get("version") + " to " + arguments.get("environment") + "."))
        // Every deploy waits for a person's approval: the turn stops and asks.
        .permissionRule(PermissionRule.ask("deploy"))
        // Sessions and their messages on files under the directory: they survive a restart.
        .dataDirectory(dataDirectory)
        // The turns' tasks on files too (by default in memory), so a waiting turn survives a restart.
        .plugin(new FileTaskQueuePlugin())
        .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
        .build();
}
```

```
<data dir>/task-queue/tasks/<task id>.json        one file per task
<data dir>/task-queue/tasks/.lock
<data dir>/task-queue/shared-state/<id>.json      the order of each session's turns
<data dir>/task-queue/shared-state/.lock
```

`ManagementRuntimeBuilder` installs this plugin and uses it where `task-queue.persistence=file`; a Spring
application where `mindconnect.task-queue.persistence=file`
([areas with a switch of their own](./index.md#areas-with-a-switch-of-their-own)).

Each directory is held by its `.lock` while the runtime is open, and a second process is refused;
several nodes on one queue need the queue in Postgres. The queue on files removes a finished task
tree an hour after it ended (`task-queue.retention`), when it opens and while it runs — it reads
every task file when it opens, and a program started per command would otherwise get slower with
its history. A turn removed so is no longer found by `TurnService.findTurn`; its messages stay with
the session. See [What is kept and what is cleaned up](./retention.md).

## What a restart keeps

A runtime started anew over the same directory finds the sessions with their messages, the stored
agents and skills, the traces and todo lists. With the turns on files it also finds a waiting turn:
`TurnService.findUnfinishedTurn(sessionId)` finds it and `TurnService.resume(turnId, …)` goes on with
it (`RestartDemo`, walked through on [Sessions](../sessions.md#across-a-restart)). What happens to a
turn that was in the middle of a model call:

- **The runtime was closed**: the queue hands the turn back as queued, and the next runtime runs it
  again from its start once its turn service is first used — the model is asked the same question
  once more.
- **The process died**: the turn is found running with nobody running it, and the next runtime
  fails it ("interrupted by restart"); the session goes on with its next turn.

Deleting a session takes its messages, its traces and its todo list with it; its own directory only
with `mindconnect.sessions.delete-directory=true` (default `false`).

## In memory

Beside the file stores there is a full in-memory family (`InMemorySessionRepository`,
`InMemorySessionMessageRepository`, …) behind `persistence.kind=memory` and in tests. Like the others
they keep a store per namespace. The trace store keeps as many LLM call traces per session as it is
told (`mindconnect.agent.trace.max-per-session`, 50), so a long-lived embedded runtime does not grow
with every turn; an installation (`ManagementRuntimeBuilder`, the Spring starters) deletes sessions
in memory after 24 hours without activity unless a retention is set.

## Next

- [Postgres](./postgres.md) — the same stores in a database.
- [What is kept and what is cleaned up](./retention.md).
