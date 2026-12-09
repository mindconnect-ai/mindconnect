---
title: How persistence works
description: Ports and adapters, how a store is chosen — plugins found through ServiceLoader, typed settings with their fallback, the DataSourceService — and how one adapter serves every namespace.
---

# How persistence works

Everything the runtime needs to remember — agents, sessions, messages, todos, LLM-call traces — is
stored through a small set of **repository ports**. Three families of adapters ship: one writes
plain files, one keeps everything in **Postgres**, one keeps it in memory for the life of the
process. One setting switches between them; nothing else in the runtime, the tools or the agents
knows the difference. How to switch is the guide
[Choosing where data is stored](./index.md); this page explains what stands behind it.

## Ports and adapters

The runtime follows a hexagonal (ports-and-adapters) design. Each persisted concept is an interface,
with an adapter per backend:

| Port | Stores | File adapter | Postgres adapter |
|------|--------|--------------|------------------|
| `AgentRepository` | Agents | `FileAgentRepository` | `PgAgentRepository` |
| `SessionRepository` | Sessions (incl. parent/child links, and what is kept with a session: attachments, approvals, the summary) | `FileSessionRepository` | `PgSessionRepository` |
| `SessionMessageRepository` | A session's messages | `FileSessionMessageRepository` | `PgSessionMessageRepository` |
| `TodoListRepository` | Session todo lists | `FileTodoListRepository` | `PgTodoListRepository` |
| `LlmCallTraceRepository` | LLM request/response traces | `FileLlmCallTraceRepository` | `PgLlmCallTraceRepository` |
| `SkillRepository` | Stored [skills](../skills.md) | `FileSkillRepository` | `PgSkillRepository` |
| `UserMemoryRepository` | What agents remember about a user | `FileUserMemoryRepository` | `PgUserMemoryRepository` |
| `LlmConfigRepository` | LLM configs (credentials encrypted) | `FileLlmConfigRepository` | `PgLlmConfigRepository` |
| `LlmPriceRepository` | LLM prices, one per config, model and period | `FileLlmPriceRepository` | `PgLlmPriceRepository` |
| `FileStore` | Uploaded files (ports in `mc-file-store-api`) | `FilesystemFileStore` | `PgFileStore` |
| `WorkflowDataRepository` | Workflow definitions ([workflow area](../../workflow/overview.md)) | `FileWorkflowDataRepository` | `PgWorkflowDataRepository` |
| `WorkflowInstanceRepository` | Suspended workflow runs | `FileWorkflowInstanceRepository` | `PgWorkflowInstanceRepository` |

Beside them stands a full in-memory family (`InMemorySessionRepository`, …), the default of every
area. A port is a plain interface — for example:

```java
public interface SessionRepository {
    Session create(Session session);
    Optional<Session> find(SessionId id);
    Optional<Session> update(SessionId id, UnaryOperator<Session> change);
    List<Session> findByUser(UserId user);
    // …
}
```

How the file adapters lay out their data is on [On files](./files.md), the tables of the Postgres
adapters on [Postgres](./postgres.md#how-the-data-is-stored).

## How a store is chosen

Each area keeps its things in memory unless a **repository plugin** for another place provides its
repositories as services, each built once, on first use. The plugins —
`FileSessionRepositoryPlugin`, `PgSessionRepositoryPlugin`, `PgAgentRepositoryPlugin`,
`PgSkillRepositoryPlugin`, `PgLlmCallTraceRepositoryPlugin`, `PgTodoListRepositoryPlugin`,
`PgUserMemoryRepositoryPlugin`, `PgMigrationPlugin`, `PgLlmRepositoryPlugin`,
`PgWorkflowRepositoryPlugin` and their `File…` counterparts — are registered in
`META-INF/services/ai.mindconnect.plugin.Plugin`, and the runtime builders install every plugin
they find there through `ServiceLoader`. Every one has an empty constructor and reads its
`PersistenceSetting` under its store's name, the data directory (`mindconnect.data.base-dir`) and,
in Postgres, its data source from the `DataSourceService`; it provides its repositories only for its
own kind. So the class path brings the candidates and the setting picks one.

Everything else asks the plugin registry for the repository: the host hands the builder its own
`registry(PluginRegistry)` and calls `registry.get(LlmConfigRepository.class)`.

### Typed settings

`PersistenceSetting` and `DataSourceSetting` are typed settings: records marked `@SettingPrefix`,
each component read under `<prefix>[.<name>].<component in kebab case>`. A named lookup falls back
component by component: `<prefix>.<name>.<component>`, then `<prefix>.<component>`, then the keys of
`@Formerly`, then `@DefaultValue`, else `null`. Plugins read one with
`registry.get(SettingService.class)`: `get(PersistenceSetting.class, "sessions")`. A setting given in
code — `setting(PersistenceSetting.of(…))` or `setting("llm-traces", …)` on a builder — comes ahead
of every setting source and falls back the same way. Components may be `String`, `int`, `long`,
`boolean`, `Duration`, `Path`, an enum, `Secret` (shown as `******`) and `List<String>`.

`PersistenceSetting` keeps `kind` (formerly the key `persistence`, default `file`) and
`datasource`; `DataSourceSetting` keeps `url`, `username`, `password` and `poolSize` (formerly
`postgres.*`). Both are written with `of(…)` and `with…`.

### Data sources

The data sources come from `DataSourceService` (module `mc-jdbc-plugin`): `HikariDataSourcePlugin`
makes one HikariCP pool per name on first use, reading the `DataSourceSetting` of that name. Where `persistence.kind` is `postgres` and a default
url is set, the default one is also the registry's `DataSource` and `Sql`, which some plugins take as
the sign that the installation is in Postgres. The Spring starter's default is the
application's own pool.

### In Spring

The runtime starter (`mc-agent-starter-session`) builds the runtime with `ManagementRuntimeBuilder`;
its stores follow `mindconnect.persistence.kind`. The persistence starters themselves keep only what
is installation-wide: the users, their API tokens and credentials. The LLM configurations come from
`LlmRepositoryPlugin` with a store plugin (`FileLlmRepositoryPlugin`, …) beside it, and keep their
credentials encrypted when the host has a key. The LLM configurations and the workflows know no
agent scope: the starter derives their `LlmScopeSupplier` and `WorkflowPartition` from the agent's
namespace. The domain modules with several repositories keep a **repository factory** per backend
the plugins use — `LlmRepositoryFactory` (LLM configs and their prices), `WorkflowRepositoryFactory`.

## One adapter, many namespaces

Every adapter — file, Postgres or memory — is built once and asks the current `Scope` on every call
which namespace to work in: a file adapter resolves that namespace's directory, a Postgres adapter
matches its `namespace` column, a memory adapter keeps a store per namespace. The scope is bound per
request (from the `/ns/{namespace}/` prefix, the `X-Mindconnect-Namespace` header, or the namespace
the user chose in the Admin UI) and per queued task; nothing above the repositories names a
namespace. Start-up work — the runtime build, the tool warm-up, the seed loaders — binds
`mindconnect.namespace` (default `local`) explicitly; a thread that binds nothing and touches a store
fails instead of working there quietly. That is also the namespace every signed-in user may work in
without an invitation. More on namespaces: [Many users and namespaces](../many-users.md).

## Next

- [A store of your own](./custom-store.md) — an adapter of your own behind the ports.
- [Migrations](./migrations.md).
