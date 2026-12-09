---
title: Getting started
sidebar_position: 1
---

# Getting started

## An agent in your own Java program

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
type's schema ([The answer as a value](./levels.md#the-answer-as-a-value)).

Streaming, approvals, sub-agents and listening are the next steps — see
[embedding the runtime](./embedding.md) and `agents/demo/mc-agent-session-demo`. Many users and
namespaces are the management runtime's, Spring Boot the starter's; which builder fits which
program is on [Entry points](./entry-points.md). For the loop without sessions see
[The bare agent loop](./agent-loop.md).

The rest of this page runs the Admin UI.

## Requirements

- Java 21
- Maven 3.9+

That's it for local use — **no Docker, no Keycloak, no database** are needed to
run the Admin UI in its default mode.

## Run it without building

If you only want to *use* the Admin UI, take a runnable jar instead of a
checkout. The `snapshot` pre-release carries the current development build of
main as a single self-contained file:

```bash
base=https://github.com/mindconnect-ai/mindconnect/releases/download/snapshot
VERSION=$(curl -sL $base/snapshot.txt | sed -n 's/^version: //p')
curl -LO $base/mc-agent-admin-ui-app-$VERSION-exec.jar
export MINDCONNECT_ENCRYPTION_SECRET_KEY="change-me-to-a-32-char-secret!!!"
java -jar mc-agent-admin-ui-app-$VERSION-exec.jar
```

The file name carries the version, so it changes when a release opens the next
one. `snapshot.txt` next to it names the current build (version, commit, build
time); the second line reads the version from it.

These are development builds, replaced in place whenever the snapshot workflow
runs. Released versions live on [Maven
Central](https://central.sonatype.com/namespace/ai.mindconnect).

Prefer not to touch a terminal at all? The [desktop
launcher](https://github.com/mindconnect-ai/mc-clients/releases/latest)
downloads either channel, edits the environment and starts and stops the
server for you.

## Build

```bash
# Build the agents sub-tree
mvn -f agents/pom.xml clean install -DskipTests
```

## Set the environment variables

Before starting, export the variables the app reads from your shell.

**Required** — the encryption key for stored LLM credentials. There is no
default on purpose (a hard-coded key would mean credentials are "encrypted" with
a publicly known value), so the app **fails to start** without it. The key is
used directly as an AES key and must be **16, 24 or 32 characters** long:

```bash
export MINDCONNECT_ENCRYPTION_SECRET_KEY="change-me-to-a-32-char-secret!!!"
```

**As needed** — an API key for whichever LLM provider you want to use, plus an
optional web-search key:

```bash
export ANTHROPIC_API_KEY=sk-ant-...   # or OPENAI_API_KEY / GEMINI_API_KEY / …
export TAVILY_API_KEY=tvly-...        # only if you use the web_search tool
```

See [environment variables](./environment-variables.md) for the full list.

## Run the Admin UI

The Admin UI runs **without authentication by default** — it starts straight
away and logs you in as a fixed dev user (`mc_user`). With the variables above
set:

```bash
mvn -f agents/platform/spring/mc-agent-admin-ui-app/pom.xml spring-boot:run
```

Then open **http://localhost:9090**.

See the [Admin UI](./admin-ui/index.md) page for what each section does, and for
how to enable Keycloak login when you deploy.

## Two ways to run

| | Best for | Auth |
|--|----------|------|
| **[Admin UI](./admin-ui/index.md)** | Visual operation: configure agents, inspect memory, traces, todos, workspace | None by default; optional Keycloak for deployments |
| **[CLI client](./cli.md)** | Fast local development in the terminal | None — runs the runtime locally |
