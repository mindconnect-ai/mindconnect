<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="../.github/assets/logo-dark.svg">
    <img alt="Mindconnect" src="../.github/assets/logo-light.svg" width="160">
  </picture>
</p>

<h1 align="center">common</h1>

Shared, dependency-light utility libraries used across the other areas
(agents, workflow, semantic-ui). Each module is independent and can be
used on its own — pull in just the one you need.

## Modules

| Module | Purpose |
|--------|---------|
| `mc-common` | Domain primitives and shared types |
| `mc-webscraper` | Web scraping and content extraction |
| `mc-pathaccessor` | Navigate and read/write nested object & JSON paths |
| `mc-script-mini` | Minimal embeddable script runner |
| `mc-schema` | A small typed model of the JSON-Schema subset inputs are declared with, built with a fluent API |
| `mc-jdbc` | Tiny JDBC helper: JSONB document tables, typed rows, transactions — no ORM |
| `mc-file-repo` | The file counterpart: JSON documents read without locks, written atomically, one writer per file across the JVM |
| `mc-scope` | Which namespace, and for whom, the current call works in — `Tenant`, `TenantScope`, `TenantMap`; no dependencies |
| `mc-shared-lock` | `SharedLockStore`: leased, token-checked mutual exclusion between processes and nodes, never waiting for a holder; its in-memory store and the contract test — no dependencies |
| `mc-shared-lock-file` | `FileSharedLockStore`: the lock on a directory, excluding between processes on one machine (OS file lock) — mc-common only |
| `mc-shared-lock-pg` | `PgSharedLockStore`: the lock on Postgres via `mc-jdbc`, single-statement compare-and-set judged by the database clock |
| `mc-plugin` | Plugin kernel: plugins, the services and contributions they share, hook points any module declares — JDK and SLF4J only |
| `mc-jackson` | Where every Jackson `ObjectMapper` comes from: `JsonMapperFactory`, with the modules it is given — Jackson databind only |
| `mc-initial-data` | Seeds an application from bundled entries on first run, never overwriting what is there — `InitialData`, `FileCopyInitialDataInstaller`, `ImportInitialDataInstaller`; SLF4J only |
| `mc-initial-data-spring` | `InitialDataPatternResolver`: a Spring resource pattern (`classpath*:initial-data/…/*.json`) as `InitialData` entries, for the starters and apps |
| `mc-jdbc-plugin` | `DataSourceService`: a host built from plugins gets its data sources by name, configured by `DataSourceSetting` and pooled with HikariCP by `HikariDataSourcePlugin` |
| `mc-jackson-plugin` | `JacksonPlugin`: a host built from plugins gets the factory with every contributed module, and its shared mapper |

## Build

```bash
mvn -f common/mc-common/pom.xml clean install
```

Each module builds independently. Java 21.
