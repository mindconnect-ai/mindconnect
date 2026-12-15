---
title: Spring Boot
description: Agents in a Spring Boot application — one dependency, the beans the starter reads and exports, models from application.yaml.
---

# Spring Boot

Demo: `SpringBootDemo` in `agents/demo/mc-agent-spring-demo`.

Needs: [`mc-agent-starter-bundle`](./dependencies.md#the-bundles) beside `spring-boot-starter`.

`mc-agent-starter-session` puts the runtime together inside a Spring Boot application: its
auto-configuration (`SessionAutoConfiguration`) runs `ManagementRuntimeBuilder` with the stores
`mindconnect.persistence.kind` names (`file`, the default, `postgres` or `memory`), the models, the
tools and the users. What the builder does is on [Many users and namespaces](./many-users.md); this
page says what goes in and what comes out.

Where the stores, the task queue, the uploads and the vector indexes keep their data, and the keys
for it, is on [Choosing where data is stored](./persistence/index.md); how long what is kept stays,
on [What is kept and what is cleaned up](./persistence/retention.md).

## One dependency

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-bom</artifactId>
            <version>@mc.version@</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <!-- The session starter, its stores on files, the built-in tools and the tools of MCP servers. -->
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-starter-bundle</artifactId>
        <type>pom</type>
    </dependency>
</dependencies>
```

The bundle brings what the session starter leaves to the application: Pebble for stored agents'
instructions (`mc-agent-loop-pebble`) and JTokkit for token counts (`mc-agent-plugin-jtokkit`) —
no dependencies of `mc-agent-starter-session`; each installs itself where it is on the class
path. The Postgres stores, the driver and the pool come only with `mc-agent-starter-postgres`;
`mindconnect.persistence.kind=postgres` without it stops the start with a message naming the
missing module, `mc-agent-postgres-bundle`, which that starter brings.

Spring Boot itself is the application's: `mc-bom` manages no Spring version, so `spring-boot-starter`
gets its version from the application's Spring Boot parent or BOM. The modules are built against
Spring Boot 3.5 and Java 21.

The smallest application is `SpringBootDemo` in
[`mc-agent-spring-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-spring-demo).

## The beans the starter reads

The starter installs every `Plugin` bean after its own plugins. It reads these beans when the runtime first
asks for them, not while it builds the runtime, so such a bean may inject the runtime itself
(`SpringAgentBeanPlugin`); an application without them gets the runtime it had:

| Bean | Becomes |
|------|---------|
| a `Tool` | a registry tool: offered to an agent that names it; tool settings and permission rules apply |
| a bean with `@ToolMethod` methods | each method a registry tool, as `MethodToolResolver.of(bean)` reads it |
| a `PermissionRule` | a permission rule of every session |
| a `SkillDefinition` | a skill beside the stored ones |
| an `AgentDefinition` | a sub-agent every session's agents may call by name; never written to the agent store |

```java
static class WorldClock {

    @ToolMethod(name = "current_time", description = "The current local time in a time zone, as hours and minutes.")
    String currentTime(@ToolParameter("IANA time zone, such as Australia/Sydney") String zone) {
        return LocalTime.now(ZoneId.of(zone)).truncatedTo(ChronoUnit.MINUTES).toString();
    }
}

/** Nothing here wires the tool: the starter offers every {@code @ToolMethod} of a bean as a tool ({@code SpringAgentBeanPlugin}). */
@Bean
WorldClock worldClock() {
    return new WorldClock();
}

@Bean
CommandLineRunner askOnce(ManagementRuntime runtime) {
    return args -> {
        AgentDefinition assistant = AgentDefinition.of("assistant", "openai")
                .withDescription("Answers briefly.")
                .withInstructions("You answer in one sentence.")
                .withTools("current_time");
        try (ManagedSessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
            String question = "What time is it in Canberra?";
            System.out.println("> " + question);
            System.out.println(session.ask(question));
        }
    };
}
```

The `ManagementRuntime` bean works in the scope of the calling thread: in a web request the
namespace and user the server's filter bound, in an application without the namespace starter its
one namespace (`mindconnect.namespace`, `local` by default). A handle it opens keeps acting for that
caller on any thread.

A tool that changes something asks before it runs; in a `CommandLineRunner` nobody answers, so use
reading tools or a `PermissionRule` bean. The whole rule:
[what asks for approval by default](./approvals.md#which-calls-ask).

## The beans the starter exports

The runtime, its registry and its scope supplier are beans, and beside them only what Spring itself wants.
Every other service of the runtime is asked of the runtime or the registry, not injected:

- the runtime: `LocalManagementRuntime managementRuntime` (closed with the context) — inject it as
  `ManagementRuntime` to use its services in the calling thread's scope, as
  `LocalManagementRuntime` for `in(scope)` and `scopeSupplier()`;
- `PluginRegistry`, the registry the runtime's plugins are installed in;
- the scope supplier, a `ThreadBoundScopeSupplier` (below);
- JSON: `ObjectMapper`, `JsonMapperFactory`, the runtime's mappers;
- with `mindconnect.persistence.kind=postgres` the runtime's `DataSource` (`mindconnectDataSource`), unless
  the application has a `DataSource` bean.

What a bean works with it gets from these: `runtime.agentManagement()`, `runtime.sessionManagement()`,
`runtime.turnService()`, `runtime.get(SessionService.class)`, `registry.get(LlmConfigRepository.class)` —
each acting in the calling thread's scope.

## Scope, own beans and the start

- The scope supplier works in one namespace, `mindconnect.namespace`. With `mc-agent-starter-namespace` it is
  strict (that starter's `StrictScope` bean): a thread with no scope bound is refused, and each request binds
  its own.
- A `ScopeSupplier` bean of the application takes the starter's place — `ScopeSupplier.withHome(…)` or
  `ScopeSupplier.strict()`. Beside the namespace starter it must be strict, else the start fails:
  `A StrictScope bean (the namespace starter's) makes the runtime's scope strict, but the application's ScopeSupplier bean has a home namespace: declare it strict, ScopeSupplier.strict(), or leave it to the starter`.
- A `LocalManagementRuntime` bean of the application takes the place of the starter's runtime. Every other
  service is replaced with a `Plugin` bean, not with a bean of its type (below).
- The runtime is built with its bean and started once every singleton is made, before the web server takes
  a request. A start that fails — a service two plugins provide, a required service nobody provides, a wrong
  setting — fails the context; the messages are on
  [Plugins and the plugin registry](./plugins.md#when-two-plugins-provide-the-same-service).

## The application's own services

The one way in is a `Plugin` bean. A bean of the service's type alone — a `DataSource`, an `EnvVarResolver`,
an `LlmModelProvider` or `LlmModelBundle` — is the application's and not taken up by the runtime. To run the
runtime on the application's database:

```java
@Bean
Plugin ownDataSource(DataSource dataSource) {
    return Plugin.of("own-data-source", registry -> registry.provide(DataSource.class, () -> dataSource));
}
```

An `EnvVarResolver` is provided the same way; a provider of the application's own is contributed,
`registry.contribute(LlmModelProvider.class, ...)` and `registry.contribute(LlmModelBundle.class, ...)`.

For the application's beans that tools and plugins use, list them in a `SpringServiceBeanPlugin`: each type
becomes a service of the runtime, `registry.get(MailAccounts.class)`, and a tool's `ToolEnvironment` finds it
there. The bean is fetched from the context when it is first asked for, so it may inject the runtime itself; a
type two plugins offer fails the start like any service provided twice, and a `decorate` wraps it.

```java
@Bean
Plugin officeServices(ApplicationContext context) {
    return new SpringServiceBeanPlugin("office-services", context, MailAccounts.class, CalendarAccounts.class);
}
```

The two plugins of the starter are a pair: with `SpringServiceBeanPlugin` the application names its service
beans; `SpringAgentBeanPlugin` finds the beans that are tools, rules, skills or agents. Today a tool may still
ask for any bean of the context that no plugin lists; that fallback is to be removed, so list what tools use.

## Models from `application.yaml`

```yaml
mindconnect:
  llm:
    configs:
      openai:
        provider: openai
        model: gpt-6-luna
        api-key: ${OPENAI_API_KEY}   # resolved by the gateway at each call, not by Spring
```

- Each entry under `mindconnect.llm.configs.<name>` is a config of that name (`LlmConfigPropertyReader`).
  It is read at start; an unknown provider or a missing field stops the start and names the property.
- A `${NAME}` stays in the config and is resolved at each call, so the key never shows in a screen or
  the REST API.
- The configs of the file are read beside the stored ones and never written to the store. **A stored
  config of the same name wins**, so a change made in the admin UI is not undone at the next start. A
  config of the file is read-only: it can be neither changed nor deleted.
- Every agent names its model. The default config — `mindconnect.llm.default-config`, else the only
  config of the file, if there is exactly one — is the one a new agent gets in the admin UI and the
  REST API when none is chosen.

Every key: [LLM configuration reference](./llm-configs-reference.md#in-a-spring-boot-application).

## The same runtime in Spring Boot

The server applications build their runtime the same way; the beans the starter reads and exports
are listed above.
`mc-agent-starter-session` is a Spring Boot starter whose
auto-configuration runs `ManagementRuntimeBuilder`, which holds the plugin list
and its order; the starter hands in what is Spring's — the settings source, the
scope, the model bundle, the models of the properties, the beans that are tools,
rules, skills and agents, and every `Plugin` bean, the other starters' among
them. The stores choose themselves by `mindconnect.persistence.kind`
(`file`, the default, `postgres` or `memory`), the scope is strict with the namespace
starter — so the runtime works in the namespace of each request — and the
settings are the `mindconnect.*` properties they always were
(`mindconnect.tools.*`, `mindconnect.agent.*`, `mindconnect.vector-store.*`,
`mindconnect.task-queue.*`, …). The starter hands the context the runtime and its
registry — a controller injects `ManagementRuntime` or `PluginRegistry` and asks
it: `runtime.agentManagement()`, `registry.get(LlmConfigRepository.class)`, … —
and, for now, every bean of the context is a fallback for the
runtime's tools; a starter lists what its tools use, as the MCP starter lists
its gateway (`SpringServiceBeanPlugin`).

An application contributes to the runtime with a bean:

```java
@Bean Plugin audit() { return new AuditPlugin(); }      // installed after the starter's own
```

The application reaches what its plugin provides through the bean `PluginRegistry` —
`registry.get(AuditLog.class)`; `LocalManagementRuntime` (also injected as `ManagementRuntime`)
is a bean as well, and `SessionService` and `TurnService` are `runtime.get(…)`.

