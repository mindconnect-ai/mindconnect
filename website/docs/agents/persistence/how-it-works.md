---
title: How persistence works
description: A store is a port (an interface), each backend is a plugin that provides it, and one setting picks which plugin does — shown in code.
---

# How persistence works

Agents, sessions, messages, todos and traces are all stored through **ports**: plain interfaces.
Plugins provide them for memory, files or Postgres, and one setting picks which. How to switch is in
the guide [Choosing where data is stored](./index.md). This page shows what stands behind it.

## Ports and adapters

A port is an interface. This is the one for sessions (excerpt from `SessionRepository`):

```java
public interface SessionRepository {
    Session insert(Session session);
    Optional<Session> findById(SessionId id);
    Optional<Session> update(SessionId id, UnaryOperator<Session> change);
    List<Session> findAll();
    boolean deleteById(SessionId id);
    // …
}
```

`AgentRepository`, `SessionMessageRepository`, `TodoListRepository`, `SkillRepository` and the
others look the same. Each has a file, a Postgres and an in-memory adapter (`FileSessionRepository`,
`PgSessionRepository`, `InMemorySessionRepository`).

An adapter reaches the runtime through a **plugin**. Here is the Postgres one for sessions (excerpt
from `PgSessionRepositoryPlugin`):

```java
public final class PgSessionRepositoryPlugin implements Plugin {

    private static final String STORE = "sessions";

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(SessionRepository.class,
                () -> new PgSessionRepository(sql.get(), registry.get(ScopeSupplier.class),
                        AccessFilterSupplier.installed(() -> registry.find(AccessFilterSupplier.class))).initSchema());
        // …
    }
}
```

The runtime builders load every plugin through `ServiceLoader`, so the module lists it in
`META-INF/services/ai.mindconnect.plugin.Plugin`:

```text
ai.mindconnect.agent.session.adapter.pg.PgSessionRepositoryPlugin
```

How the adapters lay out their data: [On files](./files.md), [Postgres](./postgres.md#how-the-data-is-stored).

## How a store is chosen

Every store plugin on the class path reads the same typed setting under its own store name, and
provides its repository only if `kind` matches its own backend (excerpt from `PersistenceSetting`):

```java
@SettingPrefix("persistence")
public record PersistenceSetting(@Formerly("persistence") @DefaultValue("file") Persistence kind, String datasource) {
    // …
}
```

A plugin reads it with `get(PersistenceSetting.class, "sessions")` on the `SettingService`. For
`sessions`, `kind` is looked up in this order:

1. a setting given in code (`setting(PersistenceSetting.of(…))` on a builder)
2. `persistence.sessions.kind`
3. `persistence.kind`
4. the former key `persistence`
5. the default, `file`

So the class path brings the candidates and the setting picks one. A store that no plugin provides
stays in memory. Everything else in the runtime just asks the registry: `registry.get(SessionRepository.class)`.
That is the store as it is, below the access checks: a host reaches sessions through
`sessionManagement()`, the `SessionService` and the `TurnService` ([Permissions](../permissions.md#where-the-runtime-asks)).

## Data sources

Postgres stores get their connection from `DataSourceService` (module `mc-jdbc-plugin`), by name (excerpt from `DataSourceService`):

```java
public interface DataSourceService {
    String DEFAULT = "default";

    DataSource get(String name);   // null is DEFAULT
    // …
}
```

`HikariDataSourcePlugin` provides it. It creates one HikariCP pool per name on first use, configured
by the `DataSourceSetting` of that name (`url`, `username`, `password`, `poolSize`). In Spring the
default is the same: a pool of the runtime's own from `mindconnect.datasource.*` (the bean
`mindconnectDataSource`), not the application's `DataSource`.

## One adapter, many namespaces

An adapter is built once and asks the current scope for the namespace on every call (excerpt from
`PgSessionRepository`):

```java
public Optional<Session> findById(SessionId id) {
    return sessions.findById(scope.namespace().value(), id.value());
}
```

A file adapter picks the namespace's directory, and a memory adapter keeps a separate store per
namespace. The scope is bound per request and per queued task. Nothing above the repositories names
a namespace. More in [Many users and namespaces](../many-users.md).

## How an enum is spelled

The stores write their records with the runtime's `ObjectMapper`, and an enum in a stored document is
its constant name: a managed agent is `"status": "ACTIVE"`, a task `"status": "QUEUED"`. An enum is its
wire name instead only when it says so with `@JsonByWireName` (`mc-common`) and has a public
`wireName()` and a public static `fromWire(String)`: `IndexKind` (`"pgvector"`), `EntityType`
(`"calendar-event"`), `RegistryItemType` (`"llm-config"`) and `ExtensionRuntime` (`"jar"`). The two
methods alone change nothing, so adding `fromWire` to an enum never changes what is stored. A change of
spelling needs a [migration](./migrations.md); `StoredEnumSpellingTest` holds every enum of a stored
document to its spelling.

One enum is spelled two ways: the type of a user memory entry is `"type": "USER"` in the JSON of
`mc_user_memory`, and `type: user` in the front matter of the Markdown file the file store writes.
Each store reads its own spelling.

## Next

- [Choosing where data is stored](./index.md): the guide.
- [A store of your own](./custom-store.md): your own adapter behind the ports.
- [Migrations](./migrations.md).
