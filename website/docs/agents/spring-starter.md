---
title: Spring Boot starter
---

# Spring Boot starter

`mc-agent-starter-session` puts the runtime together inside a Spring Boot application: its
auto-configuration (`SessionAutoConfiguration`) runs `ManagementRuntimeBuilder` with the stores
`mindconnect.persistence` names (`file`, the default, `postgres` or `memory`), the models, the tools and
the users. What the builder does is on [embedding](./embedding.md#the-same-runtime-in-spring-boot);
this page says what goes in and what comes out.

## One dependency

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-bom</artifactId>
            <version>${mindconnect.version}</version>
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
`mindconnect.persistence=postgres` without it stops the start with a message naming it.

The smallest application is `SpringBootDemo` in
[`mc-agent-spring-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-spring-demo).

## The beans the starter reads

The starter installs every `Plugin` bean after its own plugins. It hands these beans to the builder
(`ApplicationPartReader`); an application without them gets the runtime it had:

| Bean | Becomes |
|------|---------|
| a `Tool` | a registry tool: offered to an agent that names it; tool settings and permission rules apply |
| a bean with `@ToolMethod` methods | each method a registry tool, as `MethodToolResolver.of(bean)` reads it |
| a `PermissionRule` | a permission rule of every session |
| a `SkillDefinition` | a skill beside the stored ones |
| an `AgentDefinition` | a sub-agent every session's agents may call by name; never written to the agent store |

From `SpringBootDemo`:

```java
@Bean
WorldClock worldClock() {            // a class with one @ToolMethod, current_time
    return new WorldClock();
}

@Bean
CommandLineRunner askOnce(SessionRuntime runtime) {
    return args -> {
        AgentDefinition assistant = AgentDefinition.of("assistant", "Answers briefly.", "You answer in one sentence.")
                .withTools(List.of("current_time"));
        Session session = runtime.openSession(assistant);
        System.out.println(runtime.ask(session.id(), "What time is it in Canberra?"));
    };
}
```

A tool that changes something asks before it runs; in a `CommandLineRunner` nobody answers, so use
reading tools or a `PermissionRule` bean. The whole rule:
[what asks for approval by default](./embedding.md#which-calls-ask).

## The beans the starter exports

Each export is the runtime's own service, `registry.get(X.class)` on the registry the starter built:

- the runtime: `SessionRuntime`, `PluginRegistry`, `SessionService`, `TurnService`;
- management: `AgentManagement`, `SessionManagement`, `ToolActivation`, `ToolRegistry`,
  `ToolRepository` (on files), `SkillRepository`, `UserSkillDirectory`, `MemoryCompaction`,
  `TodoListService`, `UserMemoryService`, `UserHome`, `WorkingDirBrowser`, `WorkingDirPolicy`;
- models and stores: `LlmConfigRepository`, `LlmPriceRepository`, `LlmCallTraceRepository`, the
  gateways (`DefaultLlmChatGateway`, `LlmEmbeddingGateway`, `LlmEmbeddingModel`,
  `LlmTranscriptionGateway`), `LocalTaskQueue`, `FileStore`, `VectorStores`,
  `WorkflowDataRepository`, `WorkflowInstanceRepository`;
- JSON: `ObjectMapper`, `JsonMapperFactory`, and `EnvVarResolver` unless the application has one.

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
- An agent that names no model runs on `mindconnect.llm.default-config`, else on the only config of the
  file, if there is exactly one.

Every key: [LLM configuration reference](./llm-configs-reference.md#in-a-spring-boot-application).
