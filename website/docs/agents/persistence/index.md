---
title: Choosing where data is stored
description: Switch every store between memory, files and Postgres with one setting, put one store such as the LLM traces somewhere else, name a second data source — in code, as properties, in Spring and in the shipped apps.
---

# Choosing where data is stored

Demos: `SessionPersistenceDemoTest`, `ManagementPersistenceDemoTest`, `MixedPersistenceDemoTest` and
`AgentAndSkillSourcesDemoTest` in `agents/demo/mc-agent-settings-demo`.

Needs: [`mc-agent-management-bundle`](../dependencies.md#the-bundles) (or `mc-agent-bundle`) and, for
Postgres, [the `-pg` modules and the Postgres driver](../dependencies.md#add-ons-without-a-bundle).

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

In Postgres a session survives a restart too, and a `DataSourceSetting` beside the
`PersistenceSetting` says how to reach the database:

```java
private SessionRuntime inPostgres(DataSourceSetting database) {
    return new SessionRuntimeBuilder()
            .modelGateway(model)
            .dataDirectory(data)
            .agent(ASSISTANT)
            .setting(PersistenceSetting.of(Persistence.POSTGRES))
            .setting(database)
            .build();
}
```

`database` says where the database is: the JDBC URL, the user, the password and, if 10 connections
are not right, the pool size. For example:

```java
DataSourceSetting database = DataSourceSetting.of(
                "jdbc:postgresql://localhost:5432/mindconnect", "mindconnect", password)
        .withPoolSize(20);
```

A server sets the same as properties:

```properties
persistence.kind=postgres
datasource.url=jdbc:postgresql://localhost:5432/mindconnect
datasource.username=mindconnect
datasource.password=${MC_DB_PASSWORD}
datasource.pool-size=20
```

The demo points `database` at a new, empty schema for each run (`DemoDatabase.freshSchema()`).

`ManagementRuntimeBuilder` takes the same settings, and one `PersistenceSetting` moves every store
of the installation — sessions, stored agents and skills, traces, todo lists, memories
(`ManagementPersistenceDemoTest`):

```java
private ManagementRuntime inPostgres(DataSourceSetting database) {
    return new ManagementRuntimeBuilder()
            .modelGateway(model)
            .dataDirectory(data)
            .setting(PersistenceSetting.of(Persistence.POSTGRES))
            .setting(database)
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

The class path brings the candidates; the setting picks one. Each store has a plugin per kind,
found on the class path through `ServiceLoader`, and each plugin provides its store only for its
own kind. A store no plugin provides stays in memory.

- **Memory and files**: nothing extra. The bundles carry the file stores.
- **Postgres without Spring**: one `-pg` module per area, as the demo's POM has them —
  `mc-agent-session-pg`, `mc-agent-management-pg`, `mc-agent-management-skill-pg`,
  `mc-agent-plugin-llmtrace-pg`, `mc-agent-tools-todo-pg`, `mc-agent-tools-usermemory-pg`,
  `mc-agent-migration-pg` (and `mc-llm-management-pg`, `mc-workflow-persistence-pg` where you keep
  LLM configurations or workflows). Each brings `mc-jdbc-plugin`, which makes one HikariCP pool per
  data source on first use. Add the driver yourself:

  ```xml
  <dependency>
      <groupId>org.postgresql</groupId>
      <artifactId>postgresql</artifactId>
      <scope>runtime</scope>
  </dependency>
  ```

  Give it a version unless your build already manages one.
- **Postgres in Spring Boot**: `mc-agent-starter-postgres` beside `mc-agent-starter-bundle`. It
  brings every `-pg` module, `mc-jdbc-plugin` and the driver.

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
