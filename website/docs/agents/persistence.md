---
title: Persistence
sidebar_position: 8
---

# Persistence

Everything the runtime needs to remember — agents, sessions, messages, todos,
LLM-call traces — is stored through a small set of **repository ports**. Three
implementations ship: the default writes plain files to disk, one keeps
everything in **Postgres**, one keeps it in memory for the life of the process.
One setting switches between them; nothing else in the runtime, the tools or
the agents knows the difference.

## Choosing the store with settings

Each store plugin — `FileSessionRepositoryPlugin`, `PgSessionRepositoryPlugin`, … — is registered in
`META-INF/services/ai.mindconnect.plugin.Plugin`, and the runtime builders install every plugin they
find there. So the class path brings the candidates, and a typed setting, `PersistenceSetting`, picks
one: each plugin reads it for its store and provides its repositories only for its own kind. A store
that no plugin provides stays in memory. With nothing set, everything is on files under the data
directory (`SessionRuntimeBuilder` without a data directory keeps everything in memory).

| Key | Value | Says |
|-----|-------|------|
| `persistence.kind` (formerly `persistence`, still read) | `file` (default), `postgres`, `memory` | where every store keeps its data |
| `persistence.<store>.kind` | as above | one store, e.g. `persistence.llm-traces.kind=postgres` |
| `persistence[.<store>].datasource` | a name | the data source a store in Postgres works on; unset, `default` |
| `datasource.url`, `.username`, `.password`, `.pool-size` (formerly `postgres.*`, still read) | | the default data source |
| `datasource.<name>.url`, … | | a named data source; what it leaves out comes from the default |

The stores are `sessions` (with their messages), `agents`, `skills`, `llm-traces`, `todo-lists`,
`user-memories`, `migrations`, `llm-configs` and `workflows`. The task queue
(`task-queue.persistence`) and the uploads (`file-store.persistence`) keep settings of their own.
In a Spring application each key is a property under `mindconnect.`, e.g.
`mindconnect.persistence.llm-traces.kind`.

In code the same is a record given to the builder, for every store or for one name:

```java
new ManagementRuntimeBuilder()
        .dataDirectory(dataDirectory)
        .setting(PersistenceSetting.of(Persistence.MEMORY))                           // persistence.kind
        .setting("llm-traces", new PersistenceSetting(Persistence.POSTGRES, "traces")) // persistence.llm-traces.*
        .setting("traces", DataSourceSetting.of(url, user, password))                 // datasource.traces.*
        // …
        .build();
```

A typed setting is a record marked `@SettingPrefix`; each component is read under
`<prefix>[.<name>].<component in kebab case>`. A named lookup falls back component by component:
`<prefix>.<name>.<component>`, then `<prefix>.<component>`, then the keys of `@Formerly`, then
`@DefaultValue`, else `null`. Plugins read one with `registry.get(SettingService.class)`:
`get(PersistenceSetting.class, "sessions")`. Components may be `String`, `int`, `long`, `boolean`,
`Duration`, `Path`, an enum, `Secret` (shown as `******`) and `List<String>`. The data sources
come from `DataSourceService` (module `mc-jdbc-plugin`): `HikariDataSourcePlugin` makes one HikariCP
pool per name on first use; the Spring starter's default is the application's own pool. A program
without Spring adds the Postgres driver itself. `mc-agent-settings-demo` shows all of this, a
Postgres included.

## Ports and adapters

The runtime starter (`mc-agent-starter-session`) builds the runtime; its stores follow
`mindconnect.persistence.kind` as above. The persistence starters themselves keep only what is
installation-wide: the users, their API tokens and credentials.

Each area keeps its things in memory unless a **repository plugin** for another place
provides its repositories as services, each built once, on first use. Every repository
plugin has an empty constructor and reads its `PersistenceSetting`, the data directory
(`mindconnect.data.base-dir`) and, in Postgres, its data source from the `DataSourceService`.
Everything else asks the plugin registry for the repository: the host hands the builder its own
`registry(PluginRegistry)` and calls `registry.get(LlmConfigRepository.class)`.
The LLM configurations come from `LlmRepositoryPlugin` with a store plugin
(`FileLlmRepositoryPlugin`, …) beside it, and keep their credentials encrypted when the host
has a key. The LLM configurations and the workflows know no agent scope: the starter
derives their `LlmScopeSupplier` and `WorkflowPartition` from the agent's namespace. The domain modules with several
repositories keep a **repository factory** per backend the plugins use —
`LlmRepositoryFactory` (LLM configs and their prices),
`WorkflowRepositoryFactory`.

The runtime follows a hexagonal (ports-and-adapters) design. Each persisted
concept is an interface, with an adapter per backend:

| Port | Stores | File adapter | Postgres adapter |
|------|--------|--------------|------------------|
| `AgentRepository` | Agents | `FileAgentRepository` | `PgAgentRepository` |
| `SessionRepository` | Sessions (incl. parent/child links, and what is kept with a session: attachments, approvals, the summary) | `FileSessionRepository` | `PgSessionRepository` |
| `SessionMessageRepository` | A session's messages | `FileSessionMessageRepository` (`sessions/<id>/messages/`) | `PgSessionMessageRepository` |
| `TodoListRepository` | Session todo lists | `FileTodoListRepository` | `PgTodoListRepository` |
| `LlmCallTraceRepository` | LLM request/response traces | `FileLlmCallTraceRepository` | `PgLlmCallTraceRepository` |
| `SkillRepository` | Stored [skills](./skills.md) | `FileSkillRepository` | `PgSkillRepository` |
| `UserMemoryRepository` | What agents remember about a user | `FileUserMemoryRepository` | `PgUserMemoryRepository` |
| `LlmConfigRepository` | LLM configs (credentials encrypted) | `FileLlmConfigRepository` | `PgLlmConfigRepository` |
| `LlmPriceRepository` | LLM prices, one per config, model and period | `FileLlmPriceRepository` | `PgLlmPriceRepository` |
| `FileStore` | Uploaded files (ports in `mc-file-store-api`) | `FilesystemFileStore` | `PgFileStore` |
| `WorkflowDataRepository` | Workflow definitions ([workflow area](../workflow/overview.md)) | `FileWorkflowDataRepository` | `PgWorkflowDataRepository` |
| `WorkflowInstanceRepository` | Suspended workflow runs | `FileWorkflowInstanceRepository` | `PgWorkflowInstanceRepository` |

A port is a plain interface — for example:

```java
public interface SessionRepository {
    Session create(Session session);
    Optional<Session> find(SessionId id);
    Optional<Session> update(SessionId id, UnaryOperator<Session> change);
    List<Session> findByUser(UserId user);
    // …
}
```

## The default: file persistence

In the Spring apps the file adapters come from the `File…RepositoryPlugin`s, which provide their
stores for `mindconnect.persistence.kind=file`, all rooted at one directory
(`mindconnect.data.base-dir`, default `data/`) and, below it, one directory per
namespace — so the data of a default install lives under `data/local/`, and a
namespace `acme` under `data/acme/`. Users, API tokens and the namespaces
themselves are installation-wide and live under `data/system/` (the
**`mc-agent-starter-file`** starter keeps those). The LLM-config repository is
wrapped in an `EncryptingLlmConfigRepository` when an encryption key is set, and LLM call traces live under `conversations/` with a
`mindconnect.agent.trace.max-per-session` retention cap (default 50).

Every adapter — file or Postgres — is built once and asks the current `Scope`
on every call which namespace to work in: a file adapter resolves that
namespace's directory, a Postgres adapter matches its `namespace` column. The
scope is bound per request (from the `/ns/{namespace}/` prefix, the
`X-Mindconnect-Namespace` header, or the namespace the user chose in the Admin
UI) and per queued task; nothing above the repositories names a namespace.
Start-up work — the runtime build, the tool warm-up, the seed loaders — binds
`mindconnect.namespace` (default `local`) explicitly; a thread that binds
nothing and touches a store fails instead of working there quietly. That is
also the namespace every
signed-in user may work in without an invitation.

This makes the runtime zero-dependency: it boots and persists with nothing but a
writable folder — no database, no migrations, ideal for local development and
single-node deployments.

### Turns on files

The sessions and their messages are not all a restart has to find: what a call asks and
what it is answered are messages of the session, but the turn that waits for the answer,
or is queued behind another, lives in the task queue, and the queue
keeps its tasks in memory unless a plugin brings another one. `FileTaskQueuePlugin`
(module `mc-agent-session-taskqueue-file`) is that plugin for files: beside the sessions
on files (`dataDirectory(...)`, under which `FileSessionRepositoryPlugin` keeps them), it provides
a queue over `mc-task-queue-file`'s stores in place of the queue in memory, under the same
data directory:

```java
new SessionRuntimeBuilder()
        .dataDirectory(dataDirectory)              // the sessions on files
        .plugin(new FileTaskQueuePlugin())          // the turns on files too
        // …
        .build();
```

```
<data.base-dir>/task-queue/tasks/<task id>.json        one file per task
<data.base-dir>/task-queue/tasks/.lock
<data.base-dir>/task-queue/shared-state/<id>.json      the order of each session's turns
<data.base-dir>/task-queue/shared-state/.lock
```

A runtime started anew over the same directory finds a waiting turn with
`TurnService.findUnfinishedTurn(sessionId)` and goes on with it through `TurnService.resume(turnId, …)`
(`RestartDemo`). What happens to a turn that was in the middle of a model call:

- **The runtime was closed**: the queue hands the turn back as queued, and the next
  runtime runs it again from its start once its turn service is first used — the
  model is asked the same question once more.
- **The process died**: the turn is found running with nobody running it, and the next
  runtime fails it ("interrupted by restart"); the session goes on with its next turn.

Every file is written to a temporary file beside it and moved into place, so a crash in
the middle of a write leaves the previous version whole. The stores keep their state in
memory and write through, which is right only for **one process per data directory**:
each directory is held by its `.lock` while the runtime is open, and a second process is
refused. Several nodes on one queue need the Postgres task store
(`mindconnect.task-queue.persistence=postgres`). The queue on files removes a finished task tree an
hour after it ended (`task-queue.retention`, the same for every queue), when it opens and while it
runs: it reads every task file when it opens, and a program started per command would otherwise get
slower with its history. A turn removed so is no longer found by `TurnService.findTurn`; its messages
stay with the session. What is kept how long, and what is cleaned up when, is on
[What is kept and what is cleaned up](./retention.md).
`ManagementRuntimeBuilder` installs this plugin where `persistence.kind` is `file`. A Spring application gets it with `mindconnect.task-queue.persistence=file`, as the
Spring CLI does by default; otherwise its queue is in memory (or in Postgres, `postgres`), whatever `mindconnect.persistence` says.

Besides the file adapters there is a full **in-memory** family
(`InMemorySessionRepository`, `InMemorySessionMessageRepository`, …) behind
the defaults of the areas — `persistence.kind=memory`, in a Spring app or in code — and in tests. Like the others they
ask the scope on every call and keep a store per namespace. The trace store is
bounded so that a long-lived embedded runtime does not grow with every turn: it
keeps as many LLM call traces per session as the plugin is told (the starter
passes `mindconnect.agent.trace.max-per-session`). Deleting a session takes its
messages, its traces and its todo list with it, in every persistence mode; its
own directory only with `mindconnect.sessions.delete-directory=true` (default
`false`).

### A store of your own

A program that keeps sessions in a database of its own implements the two session ports —
often in one object — and hands them to `SessionRuntimeBuilder` in a plugin without a class of its
own:

```java
UserStore store = new UserStore();     // implements SessionRepository, SessionMessageRepository
try (SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(config)
        .plugin(Plugin.of("user-store", registry -> {
            registry.provide(SessionRepository.class, () -> store);
            registry.provide(SessionMessageRepository.class, () -> store);
        }))
        .build()) {
    // …
}
```

That is thirteen methods: seven of `SessionRepository` (`create`, `find`, `update`, `findAll`,
`delete`, `findSteering`, `updateSteering`) and six of `SessionMessageRepository`
(`findBySession`, `findByTurn`, `append`, `restore`, `update`, `deleteRange`). `findByTurn` is read
at every step of a turn, so it answers without reading the rest of the session. `findByUser` and `findByParent`
are read from `findAll`, and `deleteBySession` is `deleteRange` over every place; a store that can
ask its database for them overrides them, as the Postgres adapters do. The runtime gives each
message its id before it is appended and puts what it reads in the order of the places, so a
store neither makes ids nor sorts. What remains the store's:

- `create` fails with an `IllegalStateException` for an id that exists already;
- `update`, `updateSteering` and the message `update` read, change and write as **one step**, so
  two callers take turns instead of overwriting each other — one transaction, or a lock. The change
  is handed what is stored at that moment, has no effect beyond what it returns, and may be run again
  by a store that retries. The answer to what a tool call asks relies on the message `update`: it is
  written onto the question only where the stored question has none, so of two answers given at once
  the first counts — with a store that reads and writes in two steps both would be delivered. A bare
  loop's `TurnJournal` promises the same of its `updateMessageMetadata`, for the same reason;
- `delete` removes the session's waiting steering messages too; `findSteering` answers
  `SessionSteering.none(id)` for a session that has none;
- a waiting steering message keeps its content parts — an image, a document — as they were said;
  a store that writes JSON writes `StoredSteering`, whose parts name their kind;
- `append` gives each message the session's **next place**, as one step per session, and a place
  once given — appended, restored, then removed — is **never given again**; `restore` keeps the
  places it is given and raises the last one;
- `deleteRange` removes the places between both, included, and says how many.

`SessionStoreContract`, published in the test-jar of `mc-agent-session`, checks all of this:
a test of the program extends it and returns `new DefaultSessionStore(store, store)`, as the test
of `OwnStorageDemo` does. A store that serves several namespaces asks the `ScopeSupplier` on every
call, as the shipped adapters do.

## Postgres

:::info Since 0.3.0
Postgres persistence ships from version **0.3.0** on. Earlier releases have
the file and in-memory adapters only.
:::

Set one variable and every port above is served by its Postgres adapter:

```bash
MC_PERSISTENCE=postgres                                   # default: file; mindconnect.persistence(.kind)
MC_POSTGRES_URL=jdbc:postgresql://localhost:5432/mindconnect
MC_POSTGRES_USER=mindconnect
MC_POSTGRES_PASSWORD=…
```

The `start.sh` scripts read these from the git-ignored `mc.env`; as Spring
properties they are `mindconnect.persistence.kind` (formerly `mindconnect.persistence`) and
`mindconnect.datasource.url` / `username` / `password` / `pool-size` (formerly
`mindconnect.postgres.*`; both are read). The Admin UI, the agent server and the
standalone workflow admin app all honour the same switch. Behind it stand two
Spring Boot starters in `agents/platform/spring/` — `mc-agent-starter-file` and
`mc-agent-starter-postgres`; an application has both on the classpath and the
property decides which one configures the repositories.

What happens on start:

- One pooled `DataSource` (HikariCP) is opened and shared by every store.
- Each store creates its tables if they are missing — `CREATE TABLE IF NOT
  EXISTS`, plus `ADD COLUMN IF NOT EXISTS` for columns a later version
  declares. There is no migration tool and nothing to run by hand; a plain
  Postgres without extensions is enough.
- The bundled [initial data](./initial-data.md) — agent definitions, LLM
  configs, skills, example workflows — is seeded into the database exactly as
  it would be seeded into `data/`: into the start-up namespace at start, into
  every other namespace on its first use, and only what the namespace never
  had (`mc_installed_seed` remembers what it had).
- Uploaded files go to the database as well (`mc_file`, content as
  `bytea`) unless `mindconnect.file-store.persistence` names another store —
  keeping records in Postgres and files on a volume is a valid pairing.
- The file adapters step back automatically. `mindconnect.data.base-dir`
  still exists for what has no database form: workflow scratch files,
  the embedding index where the database has no pgvector, code-execution mounts.

### How the data is stored

Each domain object is one row: the whole object as a **JSONB document**, with
the few values a query filters, sorts or lists by as ordinary columns beside
it — the id, a namespace, a name, a sequence number, a timestamp. The document
is the truth and the columns are the index; both are written in the same
statement. The namespace column is part of every primary key and every query,
so two processes bound to different namespaces can share one database. A document in the database is the same JSON the file adapter would
have written, rendered by the application's `ObjectMapper`.

The tables are named `mc_managed_agent`, `mc_session`, `mc_session_message` (with
`mc_session_message_seq`, each session's last place),
`mc_todo_list`, `mc_llm_call_trace`,
`mc_skill`, `mc_user_memory`, `mc_llm_config`, `mc_llm_price`,
`mc_workflow`, `mc_workflow_instance`, `mc_file`, `mc_vector_store_template`,
`mc_vector_store_instance` and `mc_vector_store_member`, plus the embedding
index `mc_embedding` and `mc_embedding_field` when the database has pgvector. `mc_conversation`
and `mc_message`, where sessions were kept before, are no longer written; the migrations read them. The small JDBC layer
underneath — `Sql`, `Row`, `DocumentTable` — lives in `common/mc-jdbc`; the
adapters are the `*-pg` modules beside their core module (`agents/platform/`, `agents/management/`, `agents/session/`, `agents/tools/`) and
`workflow/mc-workflow-persistence-pg` modules, the Spring wiring is
`mc-agent-starter-postgres`.

One list is read without touching a document at all:
`LlmCallTraceRepository.findHeadersBySession` returns
`LlmCallTraceHeader` — a view the aggregate implements itself — straight
from the columns.

### What stays on disk

The vector stores keep nothing on disk in Postgres mode — as long as the
database has the pgvector extension. Their registry of templates and instances
is in `mc_vector_store_template` and `mc_vector_store_instance` (filled once
per namespace from `vector-stores/templates|instances`), and their vectors are
in the embedding index, the table `mc_embedding` of the application's own
database, which needs no URL of its own. A plain
`postgres:16-alpine` has no pgvector; then the index is on files, under
`<data-dir>/<namespace>/embeddings`, with a warning at
start. Install pgvector into the image — for an existing Alpine data directory
an Alpine build, since a Debian image changes the text collation — see
[Vector store](./vector-store.md#the-embedding-index).

### Embedding without Spring

Each area brings a repository plugin per place it can keep things in: `PgSessionRepositoryPlugin`,
`PgAgentRepositoryPlugin`, `PgSkillRepositoryPlugin`, `PgLlmCallTraceRepositoryPlugin`,
`PgTodoListRepositoryPlugin`, `PgUserMemoryRepositoryPlugin`, `PgMigrationPlugin`,
`PgLlmRepositoryPlugin` (with `LlmRepositoryPlugin`) and `PgWorkflowRepositoryPlugin` (with
`WorkflowRepositoryPlugin`), beside their `File…` counterparts. With the module on the class path the
builders find the plugin; `setting(PersistenceSetting.of(Persistence.POSTGRES))` and a
`DataSourceSetting` switch to it, as [above](#choosing-the-store-with-settings).
The uploads go where `mindconnect.file-store.persistence` says — unset, into the database
under Postgres persistence and onto the filesystem otherwise.

### Moving an installation

There is no automatic migration from `data/` to Postgres. A fresh Postgres
start seeds the bundled defaults; your own agents, sessions and conversations
would need to be re-created or copied by a script through the two adapter
families — both speak the same JSON, so that script is a read-and-save loop.

Workflows are the exception: the first time a namespace is used on Postgres,
the definitions and suspended runs the file stores kept under
`<data dir>/<namespace>/workflows` are imported, when `mc_workflow` and
`mc_workflow_instance` have nothing for the namespace yet. Once — a row in
`mc_workflow_import` records it, so what is deleted later stays deleted — and
the files are left where they are.

### Testing against Postgres

The adapter tests run against a real Postgres and skip themselves when none
answers on `localhost:5433`:

```bash
podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie
```

Override with `MC_JDBC_TEST_URL`, `MC_JDBC_TEST_USER`, `MC_JDBC_TEST_PASSWORD`.

## Migrations

What a new version needs changed in stored data is a **migration**: a Java
class in `agents/management/mc-agent-migration` that implements `Migration` — an
id, the version of mindconnect it came with, and `migrate()`. The runner
applies the migrations a namespace has not had yet, ordered by version, and
logs each one with that namespace's data: the table `mc_migration` in Postgres,
`<namespace>/system/migrations/<id>.json` on files. The highest version in the
log is the version the namespace's data is at. A migration that fails is not
logged, stops the ones after it, and runs again on the next start, so a
migration must leave what it finds done already.

The runtime starter runs them in every namespace the first time it is used
after start (all existing namespaces are used at start), before anything else
works there; `mindconnect.migrations.enabled=false` switches that off. Another
module adds one by contributing a `Migration` to the plugin registry.

The first migration, `earlier-runtime` (0.9.0), takes over what the earlier
runtime kept: its agents (`mc_agent_definition`, `system/agents/`) become
managed agents, its sessions (`mc_agent_session`, `sessions/<id>/session.json`)
sessions of the runtime with the same ids, and each conversation the session's
messages, with their ids, places and times, plus its latest summary. A second,
`session-conversations`, moves the messages of sessions this runtime kept as
conversations before sessions had a repository of their own. Both read the
old data as it lies, without the classes that wrote it, and leave it where it
is.

## Other databases

Every storage concept is a port, so a third backend means implementing those
interfaces — the Postgres adapters are the template: a few dozen lines each
on top of `mc-jdbc`, with the same `@ConditionalOnProperty` switch. Because
each port is independent you can also migrate incrementally, one repository
at a time.
