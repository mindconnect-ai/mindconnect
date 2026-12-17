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
optional in `mc-agent-starter-session`, which installs each where its library is on the class
path. The Postgres stores, the driver and the pool come only with `mc-agent-starter-postgres`;
`mindconnect.persistence.kind=postgres` without it stops the start with a message naming it.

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

Each export is the runtime's own service, `registry.get(X.class)` on the registry the starter built:

- the runtime: `LocalManagementRuntime managementRuntime` (closed with the context) — inject it as
  `ManagementRuntime` to use its services in the calling thread's scope, as
  `LocalManagementRuntime` for `in(scope)` and `scopeSupplier()` —, `PluginRegistry`, and the two services,
  `SessionService` and `TurnService`, for a bean that works with sessions or turns as such, in the
  calling thread's scope;
- management: `AgentManagement`, `SessionManagement`, `ToolActivation`, `ToolRegistry`,
  `ToolRepository` (on files), `SkillRepository`, `UserSkillDirectory`, `MemoryCompaction`,
  `TodoListService`, `UserMemoryService`, `UserHome`, `WorkingDirBrowser`, `WorkingDirPolicy`;
- models and stores: `LlmConfigRepository`, `LlmPriceRepository`, `LlmCallTraceRepository`, the
  gateways (`DefaultLlmChatGateway`, `LlmEmbeddingGateway`, `LlmEmbeddingModel`,
  `LlmTranscriptionGateway`), `LocalTaskQueue`, `FileStore`, `VectorStoreService`,
  `WorkflowDataRepository`, `WorkflowInstanceRepository`;
- JSON: `JsonMapperFactory`, and the runtime's `ObjectMapper` under the name `mindconnectObjectMapper`
  (`SessionAutoConfiguration.OBJECT_MAPPER`), only for an injection point with that `@Qualifier`. The
  application's `ObjectMapper` stays its own — Spring Boot's, as `spring.jackson.*` says, or a bean of the
  application — and the starter's controllers and converters write with the runtime's, so the REST API, its
  streams and the voice socket send the same JSON whatever the application sets. A `JsonMapperCustomizer` bean
  changes the runtime's mapper.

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
scope, the queue, the model bundle, the users', namespaces' and extensions'
`Plugin` beans — and the stores by `mindconnect.persistence.kind`
(`file`, the default, `postgres` or `memory`), the scope from the namespace
starter — so the runtime works in the namespace of each request — and the
settings are the `mindconnect.*` properties they always were
(`mindconnect.tools.*`, `mindconnect.agent.*`, `mindconnect.vector-store.*`,
`mindconnect.task-queue.*`, …). The starter hands the runtime's services to the
context — a controller injects `AgentManagement`, `LlmConfigRepository`,
`ToolRegistry`, … — each of those beans being nothing but
`registry.get(X.class)` on the registry the starter handed the builder. The other
way round, a bean becomes a service of the runtime only where a plugin provides it —
`SpringServiceBeanPlugin`, as the MCP and virtual environment starters do for the
gateway and the workspaces.

An application contributes to the runtime with a bean:

```java
@Bean Plugin audit() { return new AuditPlugin(); }      // installed after the starter's own
```

The application reaches what its plugin provides through the bean `PluginRegistry` —
`registry.get(AuditLog.class)`; `LocalManagementRuntime` (also injected as `ManagementRuntime`),
`SessionService` and `TurnService` are beans as well.

