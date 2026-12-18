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

## A host from zero

A new host is three files: the POM, `application.yaml` and one class. What the class declares is on
this page: [the beans the starter reads](#the-beans-the-starter-reads),
[the application's own services](#the-applications-own-services) and [a web host](#a-web-host).

### The POM

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <!-- Spring Boot is the application's: its parent manages the Spring versions and the plugins. -->
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.5.13</version>
        <relativePath/>
    </parent>

    <groupId>com.example</groupId>
    <artifactId>agent-host</artifactId>
    <version>1.0.0</version>

    <properties>
        <java.version>21</java.version>
    </properties>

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
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-agent-starter-bundle</artifactId>
            <type>pom</type>
        </dependency>
        <!-- A host without a web server takes spring-boot-starter instead, as the demo does. -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

An application with a parent of its own imports `spring-boot-dependencies` beside `mc-bom` instead.
The other starters, one row each, are on
[Dependencies & bundles](./dependencies.md#the-spring-boot-starters).

### `application.yaml`

```yaml
mindconnect:
  namespace: local          # the one namespace the host works in; local is the default
  data:
    base-dir: ./data        # where the files are kept, a folder per namespace; data is the default
  persistence:
    kind: file              # file (the default), postgres or memory
  encryption:
    secret-key: ${MINDCONNECT_ENCRYPTION_SECRET_KEY}   # 16, 24 or 32 characters
  llm:
    configs:
      openai:
        provider: openai
        model: gpt-6-luna
        api-key: ${OPENAI_API_KEY}   # resolved by the gateway at each call, not by Spring
```

- Only the model is needed; the other keys have the defaults shown. The model's keys are under
  [Models from `application.yaml`](#models-from-applicationyaml).
- `mindconnect.encryption.secret-key` is the key stored secrets are encrypted with. A host on the starter
  starts without it, stores them unencrypted and warns in the log (`No SecretCipher — …`). Written as
  above, Spring resolves the variable, and the start fails when it is not set. A key of another length
  than 16, 24 or 32 characters stops the start. MCP registrations are encrypted with the same key
  ([MCP servers](./mcp.md#in-spring)).
- `memory` keeps nothing after the run. `postgres` needs `mc-agent-starter-postgres` and
  `mindconnect.datasource.*` ([Choosing where data is stored](./persistence/index.md)).

Every key: [Environment variables](./environment-variables.md#runtime-configuration-spring-properties).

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

A rule, a skill and a sub-agent are beans of the same kind:

```java
/** The clock only reads: no session asks before it runs. */
@Bean
PermissionRule allowClock() {
    return PermissionRule.allow("current_time");
}

@Bean
SkillDefinition houseStyle() {
    return SkillDefinition.of("house-style", "How we write to customers.",
            "Write short sentences. Name the time zone with every time.");
}

@Bean
AgentDefinition translator() {
    return AgentDefinition.of("translator", "openai")
            .withDescription("Translates a text into German.")
            .withInstructions("Answer with the German translation and nothing else.");
}
```

An agent uses them by name: `.withSkills("house-style")` and `.withSubAgents("translator")` on its
`AgentDefinition`. The second argument of `AgentDefinition.of` is the name of an LLM config.

## A web host

A controller injects `ManagementRuntime`, creates a session and asks:

```java
@RestController
class ChatController {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "openai")
            .withInstructions("You answer in one sentence.")
            .withTools("current_time");

    private final ManagementRuntime runtime;

    ChatController(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** A new session and the answer to its first message. */
    @PostMapping("/chat")
    Map<String, String> start(@RequestBody String message) {
        ManagedSession session = runtime.sessionManagement().createSession(SessionSpec.of(ASSISTANT));
        String answer = runtime.turnService().ask(session.id(), message);
        return Map.of("sessionId", session.id().value(), "answer", answer);
    }

    /** The next message of a session, not waited for: the turn runs on and its id is returned. */
    @PostMapping("/chat/{sessionId}")
    String next(@PathVariable String sessionId, @RequestBody String message) {
        TurnId turn = runtime.turnService().submit(TurnRequest.text(SessionId.of(sessionId), message), TurnListener.NOBODY);
        return turn.value();
    }
}
```

`ask` waits for the answer; `submit` returns at once, and `awaitStandstill(turn)` or a `TurnListener`
follows the turn ([Streaming](./streaming.md)).

Without the namespace starter every request is the same caller: the system of the one namespace,
`mindconnect.namespace`, with no user. A session made with `SessionSpec.of(agent)` belongs to the user
`local`, and `runtime.openSession(agentId)`, which opens a stored agent for the caller's user, fails with
`The scope local (system) has no user`. Who may call the controller is the application's to decide.

Add `mc-agent-starter-namespace` when requests belong to different users or namespaces. It makes the
scope strict and binds the namespace and the signed-in user to each request
([Scope, own beans and the start](#scope-own-beans-and-the-start)). It brings `mc-agent-security`, the
parts for sign-in — bearer tokens of an identity provider, API tokens, the user record — and with it
Spring Security, so the application then declares its `SecurityFilterChain`
([Authentication](./authentication.md)). It also brings the REST API (`mc-agent-api-rest`).

## The beans the starter exports

The runtime, its registry and its scope supplier are beans, and beside them only what Spring itself wants.
Every other service of the runtime is asked of the runtime or the registry, not injected:

- the runtime: `LocalManagementRuntime managementRuntime` (closed with the context) — inject it as
  `ManagementRuntime` to use its services in the calling thread's scope, as
  `LocalManagementRuntime` for `in(scope)` and `scopeSupplier()`;
- `PluginRegistry`, the registry the runtime's plugins are installed in;
- the scope supplier, a `ThreadBoundScopeSupplier` (below);
- JSON: `JsonMapperFactory`, and the runtime's `ObjectMapper` under the name `mindconnectObjectMapper`
  (`SessionAutoConfiguration.OBJECT_MAPPER`), not a default candidate: only an injection point with
  `@Qualifier(SessionAutoConfiguration.OBJECT_MAPPER)` gets it (below);
- with `mindconnect.persistence.kind=postgres` the runtime's `DataSource` (`mindconnectDataSource`), unless
  the application has a `DataSource` bean.

What a bean works with it gets from these: `runtime.agentManagement()`, `runtime.sessionManagement()`,
`runtime.turnService()`, `runtime.get(SessionService.class)`, `registry.get(LlmConfigRepository.class)` —
each acting in the calling thread's scope.

The application's `ObjectMapper` stays the application's: Spring Boot's, made as `spring.jackson.*` says, or
one of its own. An injection point of type `ObjectMapper` gets that one. The runtime's mapper is built from
the modules its plugins contribute; neither Spring Boot's mapper nor `spring.jackson.*` change it, and the
starters' controllers write with it, so what goes over the wire is the same whatever the application sets.
To change the runtime's mapper, declare a `JsonMapperCustomizer` bean (`ai.mindconnect.jackson.plugin`); the
starter contributes every such bean to the runtime.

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
beans; `SpringAgentBeanPlugin` finds the beans that are tools, rules, skills or agents. A bean no plugin lists
is not a service of the runtime: a tool that asks its `ToolEnvironment` for it finds nothing.

## Choosing among plugins: `ManagementRuntimeBuilderCustomizer`

What a `Plugin` bean cannot decide is said on the starter's builder: which of two plugins of one name is
installed (`preferPlugin`, see [alternatives](./plugins.md#alternatives-one-name-several-implementations)),
which of the installation's own is left out (`without`). A `ManagementRuntimeBuilderCustomizer` bean
(`ai.mindconnect.agent.starter.session`) gets the `ManagementRuntimeBuilder`; the starter applies every such
bean, in Spring's bean order, after it added the `Plugin` beans and right before it installs the runtime.

```java
@Bean
ManagementRuntimeBuilderCustomizer ownSessionStore() {
    return builder -> builder.preferPlugin("session-repository-file", "in-memory");
}
```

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
The other way round, a bean becomes a service of the runtime only where a plugin
provides it — `SpringServiceBeanPlugin`, as the MCP and virtual environment
starters do for the gateway and the workspaces.

An application contributes to the runtime with a bean:

```java
@Bean Plugin audit() { return new AuditPlugin(); }      // installed after the starter's own
```

The application reaches what its plugin provides through the bean `PluginRegistry` —
`registry.get(AuditLog.class)`; `LocalManagementRuntime` (also injected as `ManagementRuntime`)
is a bean as well, and `SessionService` and `TurnService` are `runtime.get(…)`.


## Writing your own starter

A library that brings a feature to Spring hosts is packaged the way the SDK's own starters are
(`mc-agent-starter-registry`, `mc-agent-starter-mcp`, `mc-agent-starter-virtual-env`). The module depends on
`mc-agent-starter-session` and `spring-boot-autoconfigure` and holds one auto-configuration class:

```java
@AutoConfiguration
@ConditionalOnProperty(prefix = "mindconnect.audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditAutoConfiguration {

    /** What works without Spring too: the library's plugin, with its settings, services and hooks. */
    @Bean
    Plugin audit() {
        return new AuditPlugin();
    }

    /** An object Spring makes; the application's own bean takes its place. */
    @Bean
    @ConditionalOnMissingBean
    AuditSink auditSink() {
        return new LogAuditSink();
    }

    /** The sink as a service of the runtime: the plugin asks for it, registry.get(AuditSink.class). */
    @Bean
    Plugin auditSinkService(ApplicationContext context) {
        return new SpringServiceBeanPlugin("audit-sink", context, AuditSink.class);
    }
}
```

The class is listed in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`,
one class name a line:

```text
com.example.audit.AuditAutoConfiguration
```

- **The way in is a `Plugin` bean.** In `install` it provides and contributes like any plugin
  ([Plugins and the plugin registry](./plugins.md)). The session starter installs every `Plugin` bean
  after its own, in Spring's bean order.
- **No order relative to `SessionAutoConfiguration` is needed** for that: the SDK's starters carry a plain
  `@AutoConfiguration`. An order is stated only for a `@ConditionalOnBean`, which sees the beans registered
  before: the MCP starter's second class is `@AutoConfiguration(after = McpGatewayAutoConfiguration.class)`,
  and the workflow starter, whose condition is the `ScopeSupplier` bean, names
  `afterName = "ai.mindconnect.agent.starter.session.SessionAutoConfiguration"`.
- **Settings** are declared by the plugin ([Settings a plugin declares](./plugins.md#settings-a-plugin-declares))
  and read with `registry.getSetting(…)`; in a Spring host the key `audit.keep-days` is the property
  `mindconnect.audit.keep-days`. A bean method that needs a value before the runtime exists reads it the
  same way with `PropertySetting.read(environment, setting)`.
- **Objects Spring makes** are listed with `SpringServiceBeanPlugin(name, context, types…)`
  ([above](#the-applications-own-services)). Give it a name no other plugin has: plugins of one name are
  [alternatives](./plugins.md#alternatives-one-name-several-implementations).
- **A service of the runtime is asked of the runtime, not injected.** A bean that needs one injects
  `PluginRegistry` or `ManagementRuntime` and calls `registry.get(X.class)`; the starter exports no
  other beans ([above](#the-beans-the-starter-exports)).
- **Conditions.** `@ConditionalOnPersistence(Persistence.POSTGRES)` (package
  `ai.mindconnect.agent.starter.session.setting`) applies where `mindconnect.persistence.kind` is of that
  kind; `@ConditionalOnUserStore` (same package) where the installation keeps users somebody can sign in
  as — the file or Postgres starter under its kind, never under `memory`; in Java,
  `PropertySetting.hasUserStore(environment, classLoader)` asks the same. The rest are Spring's: `@ConditionalOnProperty` for a switch, `@ConditionalOnWebApplication` and
  `@ConditionalOnClass(name = …)` for web parts and optional modules. For a value that may come from an
  empty placeholder, the virtual-env starter uses
  `@ConditionalOnExpression("!'${mindconnect.virtual-env.client.url:}'.isBlank()")`, since
  `@ConditionalOnProperty` counts an empty value as set.

**When not to write a starter.** A feature that needs nothing of Spring is a plain `Plugin` listed in
`META-INF/services/ai.mindconnect.plugin.Plugin`. Every builder finds it through `ServiceLoader`, the
session starter's too, so it works in a Spring host and in a program without Spring
([Plugins found on the class path](./plugins.md#plugins-found-on-the-class-path)). Write a starter only
for what Spring must make or decide: beans, conditions, web endpoints.
