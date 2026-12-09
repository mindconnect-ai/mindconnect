---
title: Quickstart
description: An agent with one annotated tool in a session, in your own Java program — the dependencies, the code, and what comes back.
---

# Quickstart

Demo: `SessionDemo` in `agents/demo/mc-agent-session-demo`.

An agent runs in a session the runtime keeps; the runtime is put together with one builder,
`SessionRuntimeBuilder`. A program needs the `mc-bom` import and three artifacts: the session
builder, our models for `model(LlmConfig…)`, and the annotations a tool is written with:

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
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-session-builder</artifactId>
    </dependency>
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-llm-model-standard</artifactId>
    </dependency>
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-loop-tool-annotation</artifactId>
    </dependency>
</dependencies>
```

`mc-agent-bundle` (`<type>pom</type>`) brings these three and more — the built-in tools, sessions and
turns on files — in one dependency ([Modules](./modules.md#dependencies--one-per-use-case)).

A tool is a method of a plain class with `@ToolMethod`, its parameters described with
`@ToolParameter`, handed to the builder as `MethodTool.of(object::method)`. This is `SessionDemo` in
`agents/demo/mc-agent-session-demo`; with `OPENAI_API_KEY` set, the second question leans on the
first, because the session keeps the conversation:

```java
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

public final class SessionDemo {

    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod(name = "in_stock", description = "How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) {
        AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Knows the warehouse.")
            .withInstructions("You answer questions about the warehouse in one sentence. Use the tools.")
            .withTools("in_stock");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
            .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
            .tool(MethodTool.of(new Warehouse()::inStock))
            .build();
             SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
            System.out.println(session.ask("How many chairs and desks are in stock?"));
            System.out.println(session.ask("And how many of both together?"));
        }
    }
}
```

It prints something like:

```text
There are 12 chairs and 3 desks in stock.
There are 15 chairs and desks altogether.
```

`openSession` opens a session and hands out a `SessionHandle`: `ask` says the question, waits for the
turn and returns the answer. Closing the runtime closes the handle and what the builder made, here
the model's HTTP client. A builder method whose optional module is missing fails at once and names
the artifact to add.

A turn that ends without an answer (it waits for a person, runs out of output tokens, is cancelled)
is thrown as a `TurnNotCompletedException` that carries the outcome. For an answer the program goes
on with rather than prints, name a type: the answer comes back as a value of it, a record or a
simple class of strings, numbers, booleans, enums and lists.

```java
record Stock(String item, int pieces) { }

Stock desks = session.ask("How many desks are in stock?", Stock.class);
```

The model still uses its tools first, then gives the answer through a tool whose parameters are the
type's schema ([The answer as a value](./capabilities.md#the-answer-as-a-value)).

## Next steps

- [Tour of the use cases](./tour.md) — streaming, images, MCP, knowledge, approvals, sub-agents,
  skills, many users and Spring Boot, each in a few lines.
- [Tools](./tools.md) — `Tool.of`, annotated methods, and tools shipped as a module.
- [Choose your level](./choose-your-level.md) — when the management runtime, the directory builder or the
  Spring starter fits better than `SessionRuntimeBuilder`; [The bare agent loop](./agent-loop.md) for
  the loop without sessions.
- [Run the Admin UI](./run-admin-ui.md) — the visual console, with no code at all.
