---
title: Plugins and the plugin registry
description: What a plugin is, the registry as the container of services, contributions and hooks, the order plugins are installed in, discovery through ServiceLoader, the start and the close as hooks, and the settings a plugin declares.
---

# Plugins and the plugin registry

Every capability of the session and management runtimes is a plugin: the stores, the model, skills,
sub-agents, permissions, memory, guards. This page explains what a plugin is and the registry it is
installed in. The practical steps are on [Guards and hooks](./guards-and-hooks.md#writing-a-plugin);
every place a plugin can step in is on [Hook points](./hook-points.md).

The types live in `mc-plugin`: `Plugin` and `PluginRegistry` in package `ai.mindconnect.plugin`, the
hook types in `ai.mindconnect.plugin.hook`, the settings in `ai.mindconnect.plugin.setting`; a bare
`AgentLoop` has no registry.

## What a plugin is

A plugin is a class implementing `Plugin`: a stable `name()` and an `install(PluginRegistry)`. In
`install` it does three kinds of things — it provides **services**, adds **contributions** and
registers **hooks**. From the extension demo's `DemoPlugin` (excerpt):

```java
@Override
public String name() {
    return "demo-dungeon";
}

@Override
public void install(PluginRegistry registry) {
    LlmCallCounter counter = new LlmCallCounter();
    registry.provide(LlmCallCounter.class, () -> counter);
    registry.provide(DiceRollRepository.class, () -> rolls(registry));
```

A plugin without a class of its own is `Plugin.of(name, install)`. `OwnStorageDemo` provides its
own store that way:

```java
.plugin(Plugin.of("user-store", registry -> {
    registry.provide(SessionRepository.class, () -> store);
    registry.provide(SessionMessageRepository.class, () -> store);
}))
```

One hook needs no class either: `Plugin.before(point, hook)`, `Plugin.after(…)` and
`Plugin.around(…)`, each optionally with an order. Each such plugin gets a name of its own, so two of
them at one point are two plugins. From `ToolBindingDemo`:

```java
static Plugin offeredTools() {
    return Plugin.after(SessionHook.TOOL_OFFER, (context, tools) -> {
        tools.forEach(tool -> System.out.printf("[offered] %s: %s %s%n", tool.name(), tool.description(),
                tool.parametersSchema()));
        return tools;
    });
}
```

## Services: one answer per type

A service has exactly one answer per type: the model gateway, the session store.

- `provide(type, factory)` offers a **lazy singleton**. The factory runs once, on the thread that
  first asks for it; another thread asking meanwhile waits. It may ask for other services; a factory
  that needs its own service is an error that names the chain.
- `provideDefault(type, factory)` offers a service only for the case that nobody provides the type,
  before or after: sessions in memory until a store plugin keeps them elsewhere.
- Who wins where two plugins provide one type is below; the order they are installed in decides none.
- `get(type)` returns the service and fails if none is provided; `find(type)` returns an `Optional`.
  `provides(type)` asks without making it; `supplier(type)` looks it up only when called, for a class
  built before its service is provided or one whose service may be replaced later.

- `decorate(type, wrapper)` wraps the service whoever provides it, before or after: every `get`,
  `find` and factory gets the wrapped one; a type nobody provides stays without. `DemoPlugin` counts
  the calls the trace store keeps:

```java
registry.decorate(LlmCallTraceRepository.class, traces -> new CountingTraceRepository(traces, counter));
```

A plugin **looks up nothing while it installs** — no `get`, `find`, `all`, `provides` — only its
settings: who provides a service may be installed after it. It asks in the factories and hooks it
registers, which run once every plugin is installed; the registry refuses a look-up during an install.

## Alternatives: one name, several implementations

Plugins of one `name()` are alternatives of each other, each with its own `implementation()` — a short
stable text such as `in-memory` or `spring`; a plugin that is no alternative keeps the default,
`default`. Of one name exactly one is installed, the others not at all: none of their services, hooks
or settings. Which one does not depend on the order they were added in:

1. the only one added;
2. else the one the host names: `registry.preferPlugin("session-repository-file", "in-memory")`, or the
   same verb on the builder; in a Spring Boot application a
   [`ManagementRuntimeBuilderCustomizer`](./spring-starter.md#choosing-among-plugins-managementruntimebuildercustomizer)
   bean calls it: `builder -> builder.preferPlugin("session-repository-file", "in-memory")`;
3. else the start fails, naming every such name at once:
   `Plugin session-repository-file comes as default and as in-memory. Choose one with preferPlugin("session-repository-file", "in-memory"), or leave one out.`

In this example `session-repository-file` is the name of the built-in session store on files, which keeps
`default`; `in-memory` is a plugin the host wrote under the same name. No two plugins the library ships
share a name.

Whose plugin it is — the program's, the runtime's own, one found on the class path — decides nothing.
A plugin added twice, the same object or one `equals` to it, is installed once; two different plugins of
one name and implementation fail the start. The registry installs what was added once something is
asked of it or it starts; the start log says which implementation was chosen and which left out.

## When two plugins provide the same service

Plugins of different names that provide one type are not alternatives, and a service has one provider:

- a `provideDefault` loses to any `provide`;
- every other double — two `provide`, two `provideDefault` with no `provide` — fails the start, all in
  one message:
  `VectorStore is provided twice: by vector-stores-pg and by acme-vector. Give them one name, as alternatives of each other, or leave one out.`

To replace a service the runtime brings there are two ways, both said where they are decided: the
runtime offers it as a default — the model ports `LlmChatGateway` and `ModelGateway`, the file store,
the data source, the env-var resolver, sessions in memory — and any plugin's `provide` takes its place;
or the replacing plugin carries the built-in's name with an implementation of its own, and the host
prefers it: `preferPlugin("session-repository-file", "in-memory")`.

The stores of one kind — on files, in Postgres — still choose themselves by their setting.

## Contributions: one of many

A contribution is one of many under a type — a tool resolver, a permission rule source, a prompt
variable provider — and every plugin's is kept. `contribute(type, value)` adds one, `all(type)` lists
them. From `CompanyPolicyDemo`:

```java
return Plugin.of("company-policy", registry -> registry.contribute(PermissionRuleSource.class, (user, directories) -> rules));
```

Contributions and hooks stand in an **order**: a number, the lower first, and of one number the one
installed first. One that states none stands at `Ordered.DEFAULT` (0). A class states its order by
implementing `Ordered`; a lambda gets it from `contribute(type, value, order)` or the hook methods
that take an `order`, and that number counts in place of one the object states. `Ordered.FIRST`
(-1000) and `Ordered.LAST` (1000) leave room on both sides. What "first" means is the type's
business: the first resolver that knows a tool, skill or agent name wins; the first
`ModelSettingsResolver`'s layers are the strongest (the default model stands at `LAST`). A
permission rule's effect has no order: the strongest rule of every source holds
([which calls ask](./approvals.md#which-calls-ask)).

Who may do what with a session is asked of contributions too: an `AccessRule` votes, the first that
does not abstain decides; a `GroupProvider` puts a user in groups; an `AccessAuditListener` is told
every decision ([Permissions](./permissions.md)).

## Hooks

A hook steps in at a named `HookPoint`: `before` (change what goes in, or stop), `around` (wrap the
work), `after` (change what comes out) and `listen` (observe only). The points of a turn are the
constants of `SessionHook`; the table and how hooks of several plugins compose are on
[Hook points](./hook-points.md).

## Install order

The builder adds the plugins in one list, each name once ([alternatives](#alternatives-one-name-several-implementations) aside). For
`SessionRuntimeBuilder` the order is (from `SessionPluginList`):

1. the host's task queue default, the JSON mappers (`JacksonPlugin`, `IdJsonPlugin`, `LlmJsonPlugin`),
   `SessionPlugin`;
2. the plugins found on the class path (below);
3. the model, `TaskQueuePlugin`, the approval memory if one was handed over, what was handed over in
   code (agents, skills, tools, guards), the prompt renderer;
4. the defaults, in the order they add to a prompt: `DateTimePlugin`, `SkillPlugin`,
   `ToolSearchPlugin`, `SubAgentPlugin`, `PermissionPlugin`, `MemoryPlugin`, `InputGuardPlugin`,
   `OutputGuardPlugin`, `ResponseReviewPlugin`, `SessionTitleGeneratorPlugin`;
5. the program's own `plugin(…)`.

A program's plugin **of a class the builder installs itself takes that one's place**, in the same
position: `.plugin(new SubAgentPlugin())` configures the sub-agents instead of adding a second set.
`without(Class)` leaves a default out. Order matters only where plugins add to the prompt or a hook point one
after another; what a plugin needs of another it asks the registry for on first use.

`ManagementRuntimeBuilder` builds on the same list and adds the installation's plugins; their order
is on [Architecture](./architecture.md#what-an-installation-adds).

## Plugins found on the class path

The builders load every plugin a jar lists in `META-INF/services/ai.mindconnect.plugin.Plugin`,
through `ServiceLoader`, sorted by name so that a run does not depend on the class path order. A
plugin of the same class the program hands over is used instead; one of the same name and another class
is an [alternative](#alternatives-one-name-several-implementations). The extension demo's file:

```text
ai.mindconnect.extension.demo.DemoPlugin
```

The store plugins are found this way and each provides its store only where the persistence setting
names its kind ([how a store is chosen](./persistence/how-it-works.md#how-a-store-is-chosen)). In a
Spring Boot application a `Plugin` bean is installed as well.

## Start and close

A host **adds** its plugins and settings (`add(plugin)`, `preferPlugin`, `set`), the registry **installs**
them, one per name, at the first look-up or at the start, then the host **starts** it.
The start and the close are hook points of the registry, `RegistryHook`, which a plugin hooks in
`install` like any other:

- `requires()` names services the plugin cannot work without. Whoever provides them may come before
  or after; when the registry starts, every missing one, and every required setting not set, is named
  at once: `No plugin provides a required service: audit needs AuditLog`.
- `before(RegistryHook.START, …)` prepares, in order: migrating the data, seeding it, checking a
  setting, binding the tools. `StartupMigrationPlugin` prepares at `Ordered.LAST`, after every
  plugin's own first look at its store.
- `after(RegistryHook.START, …)` takes up work that runs by itself, on a queue say, once every plugin
  has prepared. After-hooks run in reverse order, as nested calls: the turns' workers begin at
  `Ordered.FIRST`, last of all.
- `after(RegistryHook.CLOSE, …)` lets go when the runtime closes, in reverse installation order; one
  that fails does not keep the others open.
- `listen(RegistryHook.INSTALL, …)` is told each plugin installed, to observe only.

A start that fails closes the registry; starting again does nothing, and so does closing again.
`RegistryHook.preparing(step)`, `working(step)` and `closing(step)` turn a `Runnable` into such a hook:

```java
registry.before(RegistryHook.START, RegistryHook.preparing(this::migrate), Ordered.LAST);
registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
```

A builder's `build()` installs and starts; `install()` hands out the runtime installed and not
started, and `runtime.start()` starts it — for a host whose own services the plugins use, such as a
Spring application, which starts the runtime once every bean is made and before its web server takes
a request.

## Settings a plugin declares

A plugin reads named settings instead of taking them in its constructor, and declares them in
`settings()`, so the host knows which exist. From `SubAgentPlugin` (excerpt):

```java
public static final Setting<Integer> MAX_DEPTH = Setting.number("agent.sub-agents.max-depth",
        "how many sessions deep a sub-agent may be").defaultsTo(DEFAULT_MAX_DEPTH);

@Override
public List<Setting<?>> settings() {
    return List.of(MAX_DEPTH);
}
```

- A setting is made with `Setting.text`, `number`, `flag`, `list`, `path` or `duration`, and **has a default
  or is required**. A required one that is not set, or one set to text that cannot be read, stops the
  host when it starts — all of them named at once, each with its plugin.
- `sharedWith(key)` makes a setting stand in for a shared one: its own key where set, the shared key
  otherwise, then the default.
- `whenNeeded()` is for a setting only one case needs. It is not checked at the start and is an error
  where it is read and missing; `findSetting` reads it as an `Optional`.
- `asSecret()` marks a key, password or token: a listing says that it is set, not what it is.
- `registry.getSetting(setting)` reads a value: one set in code with `registry.set(setting, value)` (the builder's
  `setting(…)`), else the `SettingSource` service under the setting's keys, else the default. Without
  a `SettingSource` every setting has its default.
- A key that is set and that no installed plugin declared is logged as a warning at the start.
- A tool reads settings through `ToolEnvironment.getSetting(…)`, such as `WebSearchToolFactory.API_KEY`;
  `registry.settings()` lists every setting a plugin declared or a tool read.
- Settings are text, numbers, switches, lists, paths and durations, fixed when the host starts. An object —
  a data source, a clock — is a service, not a setting.

How a program gives the values is on [Guards and hooks](./guards-and-hooks.md#giving-a-plugin-its-settings).

## The registry of a runtime

Each runtime has one registry, a `DefaultPluginRegistry` the builder makes. A host that wants more
than the runtime hands out makes its own and passes it with `registry(…)`; what it added or
provided there before comes first, and the runtime starts and closes it. From `SettingsDemo`:

```java
PluginRegistry registry = new DefaultPluginRegistry();
registry.provide(SettingSource.class, () -> SettingSource.of(Map.of(
    "agent.sub-agents.max-depth", "2",
    "agent.tools.permission-mode", "ask")));

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .registry(registry)
```

```java
for (Setting<?> setting : registry.settings()) {
```

Without a registry of its own, a program asks the runtime: `runtime.get(Class)` on `SessionRuntime`
and `ManagementRuntime` returns what a plugin provides — the `LlmCallTraceRepository` of the trace
plugin, say — and fails if nothing does. It is the service as the registry holds it: with the access
plugin the checked one, where the type is checked ([where the runtime asks](./permissions.md#where-the-runtime-asks)).
The `SessionRepository` is not — it is the store below the checks —, so a host reaches sessions through
`sessionManagement()`, the `SessionService` and the `TurnService`, not through the repository.

A builder that builds on `SessionRuntimeBuilder` and installs plugins of its own first takes
`registryWithSettings()`: the registry the runtime will be installed in, with every setting given and no
plugin installed yet, the same registry each time.
