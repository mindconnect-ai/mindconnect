---
title: Choosing where data is stored
description: Switch every store between memory, files and Postgres with one setting, put one store such as the LLM traces somewhere else, name a second data source — in code, as properties, in Spring and in the shipped apps.
---

# Choosing where data is stored

Demos: `SessionPersistenceDemoTest`, `ManagementPersistenceDemoTest`, `MixedPersistenceDemoTest` and
`AgentAndSkillSourcesDemoTest` in `agents/demo/mc-agent-settings-demo`.

Needs: see [What the class path must contain](#what-the-class-path-must-contain).

Sessions, messages, stored agents and skills, LLM traces, todo lists, user memories and the
migration log are each kept by a **store**. Where a store keeps its data is one setting,
`PersistenceSetting`: `MEMORY`, `FILE` or `POSTGRES`. Your program stays the same; only the setting
changes. How the stores are built behind that is on [How persistence works](./how-it-works.md).

The demos of this page are tests, not programs with a `main`, and need no model key. The Postgres
parts run against `MC_JDBC_TEST_URL` (by default `jdbc:postgresql://localhost:5433/postgres`) and are
skipped when no database answers:

```bash
mvn -pl agents/demo/mc-agent-settings-demo test
```

## The default

With nothing set, every store is on files under the data directory — `dataDirectory(path)` in code,
`mindconnect.data.base-dir` (default `data/`) in Spring. A `SessionRuntimeBuilder` without a data
directory keeps everything in memory. What lies where on disk, and what a restart finds, is on
[On files](./files.md).

## Every store at once

Give the builder a `PersistenceSetting`; it is the only difference between the three kinds
(`SessionPersistenceDemoTest`).

In memory, a session ends with the runtime:

```java
private SessionRuntime inMemory() {
    return new SessionRuntimeBuilder()
            .modelGateway(model)
            .dataDirectory(data)
            .agent(ASSISTANT)
            .setting(PersistenceSetting.of(Persistence.MEMORY))
            .build();
}
```

On files, under the data directory, a session survives a restart:

```java
private SessionRuntime onFiles() {
    return new SessionRuntimeBuilder()
            .modelGateway(model)
            .dataDirectory(data)
            .agent(ASSISTANT)
            .setting(PersistenceSetting.of(Persistence.FILE))
            .build();
}
```

In Postgres a session survives a restart too; a `DataSourceSetting` with the JDBC URL, user and
password says how to reach the database:

```java
private SessionRuntime inPostgres(String jdbcUrl) {
    return new SessionRuntimeBuilder()
            .modelGateway(model)
            .dataDirectory(data)
            .agent(ASSISTANT)
            .setting(PersistenceSetting.of(Persistence.POSTGRES))
            .setting(DataSourceSetting.of(jdbcUrl, USER, PASSWORD))
            .build();
}
```

A server says the same with `persistence.kind=postgres` and `datasource.url`, `.username`,
`.password` ([all keys](#the-same-as-properties)).

`ManagementRuntimeBuilder` takes the same settings, and one `PersistenceSetting` moves every store
of the installation — sessions, stored agents and skills, traces, todo lists, memories
(`ManagementPersistenceDemoTest`):

```java
private ManagementRuntime inPostgres(String jdbcUrl) {
    return new ManagementRuntimeBuilder()
            .modelGateway(model)
            .dataDirectory(data)
            .setting(PersistenceSetting.of(Persistence.POSTGRES))
            .setting(DataSourceSetting.of(jdbcUrl, USER, PASSWORD))
            .build();
}
```

The data directory is required all the same; in memory and in Postgres the stores write nothing
there.

## One store somewhere else

A setting given with a name is for one store. `MixedPersistenceDemoTest` keeps everything in memory
except the LLM traces, which go to a Postgres database of their own:

```java
try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
        .chatGateway(ANSWERING).defaultModel("fast")
        .dataDirectory(data)
        .registry(registry)
        .setting(PersistenceSetting.of(Persistence.MEMORY))
        .setting("llm-traces", PersistenceSetting.of(Persistence.POSTGRES).withDatasource("traces"))
        .setting("traces", traces)
        .build()) {
```

Read the three settings from the top:

- `PersistenceSetting.of(Persistence.MEMORY)` is for every store;
- `setting("llm-traces", …)` is for the store `llm-traces` alone: Postgres, on the data source named
  `traces`;
- `setting("traces", traces)` is that data source, a `DataSourceSetting`. What a named data source
  leaves out — the user, say, in `DataSourceSetting.of(url)` — comes from the default one.

A named setting is read first, component by component, and what it leaves `null` comes from the
unnamed one. The same without a database keeps the traces alone on files, so they outlive the
sessions in memory:

```java
.setting(PersistenceSetting.of(Persistence.MEMORY))
.setting("llm-traces", PersistenceSetting.of(Persistence.FILE))
```

The stores are named `sessions` (with their messages), `agents`, `skills`, `llm-traces`,
`todo-lists`, `user-memories`, `migrations`, `llm-configs` and `workflows`.

## The same as properties

Every setting is also a key, and a key is read wherever the runtime finds its settings. The demo
above, said as keys:

```properties
persistence.kind=memory
persistence.llm-traces.kind=postgres
persistence.llm-traces.datasource=traces
datasource.traces.url=jdbc:postgresql://db/traces
```

| Key | Value | Says |
|-----|-------|------|
| `persistence.kind` (formerly `persistence`, still read) | `file` (default), `postgres`, `memory` | where every store keeps its data |
| `persistence.<store>.kind` | as above | where one store keeps its data |
| `persistence[.<store>].datasource` | a name | the data source a store in Postgres works on; unset, the default |
| `datasource.url`, `.username`, `.password`, `.pool-size` (formerly `postgres.*`, still read) | | the default data source; `pool-size` defaults to 10 |
| `datasource.<name>.url`, … | | a named data source; what it leaves out comes from the default |
| `task-queue.persistence` (Spring only; formerly `task-queue.store`) | `memory` (default), `file`, `postgres` | the turns' task queue, see [below](#areas-with-a-switch-of-their-own) |
| `file-store.persistence` (formerly `file-store.backend`) | `file`, `postgres`, or a backend of the SPI | the uploads; unset, `postgres` under Postgres persistence and `file` otherwise |
| `vector-store.persistence` (formerly `vector-store.backend`) | `file`, `postgres` | the vector indexes; unset, as the persistence says |

### In Spring

In a Spring application each key is a property under `mindconnect.`:

```yaml
mindconnect:
  persistence:
    kind: postgres
    llm-traces:
      datasource: traces
  datasource:
    url: jdbc:postgresql://localhost:5432/mindconnect
    username: mindconnect
    password: ${MC_POSTGRES_PASSWORD}
    traces:
      url: jdbc:postgresql://traces-db:5432/traces
```

Here every store is in Postgres, and the traces are in a second database. The Spring starter's
default data source is the application's own pool; a named one is a pool of its own.
`mindconnect.persistence.kind=postgres` without `mc-agent-starter-postgres` on the class path stops
the start with a message naming it.

### In the shipped apps

The shipped apps (the Admin UI, the agent server) read the default from environment variables, in
the `start.sh` scripts from the git-ignored `mc.env`. Their `application.yaml` binds them to the
former keys `mindconnect.persistence` and `mindconnect.postgres.*`, which are still read:

```bash
MC_PERSISTENCE=postgres                                   # default: file
MC_POSTGRES_URL=jdbc:postgresql://localhost:5432/mindconnect
MC_POSTGRES_USER=mindconnect
MC_POSTGRES_PASSWORD=…
```

Every variable: [Environment variables](../environment-variables.md).

## Areas with a switch of their own

Three areas do not follow `persistence.kind` alone:

- **The turns' task queue.** `ManagementRuntimeBuilder` keeps it on files where `persistence.kind`
  is `file`, and in memory otherwise. A `SessionRuntimeBuilder` keeps it in memory unless a plugin
  such as `FileTaskQueuePlugin` brings another ([Turns on files](./files.md#turns-on-files)). A Spring
  application reads `mindconnect.task-queue.persistence` (`memory`, the default, `file` or
  `postgres`) whatever the persistence says; the Spring CLI sets `file`. `postgres` needs
  `mindconnect.persistence.kind=postgres` and is what several nodes on one queue need. The queue
  alone, without agents: [JDBC persistence & clustering](../../taskqueue/persistence-and-clustering.md).
- **Uploaded files** go where `file-store.persistence` says: `file` under the data directory,
  `postgres` (table `mc_file`) or a backend registered for the file store SPI. Unset, into the
  database under Postgres persistence and onto the filesystem otherwise — records in Postgres and
  files on a volume is a valid pairing.
- **The vector indexes** go where `vector-store.persistence` says: `postgres` (pgvector) or `file`.
  Unset, they are in the database `vector-store.url` names when one is set, else in the
  application's database under Postgres persistence, and on files otherwise. See
  [Knowledge](../knowledge.md#the-embedding-index).

The users, their API tokens and credentials of a Spring installation are kept by the persistence
starters — `mc-agent-starter-file` or `mc-agent-starter-postgres`, following
`mindconnect.persistence.kind`. What has no database form — workflow scratch files, the embedding
index without pgvector, code-execution mounts — stays under the data directory
([Postgres](./postgres.md#what-stays-on-disk)).

## What the class path must contain

The class path brings the candidates, the setting picks one: each store has one plugin per kind,
found through `ServiceLoader`. A store no plugin provides stays in memory.

| Kind | Without Spring | Spring Boot |
|---|---|---|
| Memory | `mc-agent-management-bundle` (or `mc-agent-bundle`) | `mc-agent-starter-bundle` |
| Files | the same, nothing extra: the bundles carry the file stores | the same |
| Postgres | the bundle, the `-pg` modules below and the Postgres driver | `mc-agent-starter-bundle` and `mc-agent-starter-postgres`: it brings the `-pg` modules and the driver |

The `-pg` modules, one per area — take those whose data you keep:

| Area | Module |
|---|---|
| Sessions and messages | `mc-agent-session-pg` |
| Stored agents | `mc-agent-management-pg` |
| Skills | `mc-agent-management-skill-pg` |
| LLM traces | `mc-agent-plugin-llmtrace-pg` |
| Todo lists | `mc-agent-tools-todo-pg` |
| User memories | `mc-agent-tools-usermemory-pg` |
| Migration log | `mc-agent-migration-pg` |
| LLM configurations | `mc-llm-management-pg` |
| Workflows | `mc-workflow-persistence-pg` |

Each brings `mc-jdbc-plugin`, which makes one HikariCP pool per data source on first use. The driver
you add yourself, with a version unless your build manages one:

```xml
<dependency>
    <groupId>org.postgresql</groupId>
    <artifactId>postgresql</artifactId>
    <scope>runtime</scope>
</dependency>
```

The full list of modules is on [Dependencies & bundles](../dependencies.md#add-ons-without-a-bundle).

## Stored agents and skills beside files

Wherever the stored agents and skills are kept, the user's home and the project a session works in
can add their own as files. `AgentAndSkillSourcesDemoTest` keeps the stored ones in Postgres or on
files and shows which one wins a name; see [Skills](../skills.md) and
[Sub-agents](../sub-agents.md).

## Next

- [On files](./files.md) — the data directory, turns that outlive the process.
- [Postgres](./postgres.md) — tables, what stays on disk, moving an installation.
- [What is kept and what is cleaned up](./retention.md) — retentions and time limits.
- [Migrations](./migrations.md) — what a new version changes in stored data.
- [A store of your own](./custom-store.md) — your own database behind the ports.
- [How persistence works](./how-it-works.md) — ports, plugins, typed settings.
