---
title: Getting started
sidebar_position: 1
---

# Getting started

## An agent in your own Java program

The agent loop is a library, put together with one builder. With
`mc-agent-bundle` on the classpath — one dependency, declared with
`<type>pom</type>` beside the `mc-bom` import, that brings `mc-agent-loop-builder`,
the model of a config, the built-in tools and the sessions (see
[Modules](./modules.md#dependencies--one-per-use-case)) — a program with one tool is this:

```java
Tool currentTime = Tool.of("current_time", "The current local time in a time zone.",
        Schema.object().prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris"))
                .require("zone"),
        arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone"))).toString());

try (AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
        .instructions("You are a helpful assistant.")
        .tool(currentTime)
        .build()) {
    InMemoryTurnJournal conversation = new InMemoryTurnJournal();
    System.out.println(loop.ask(conversation, "What time is it in Tokyo?"));
    System.out.println(loop.ask(conversation, "And in Berlin?"));   // the same conversation
}
```

Closing the loop closes what the builder made for it, here the model's HTTP
client. A builder method whose optional module is missing fails at once and
names the artifact to add.

`loop.ask` returns the answer; a turn that ends without one (it waits for a
person, runs out of output tokens, is cancelled) is thrown as a
`TurnNotCompletedException` that carries the outcome. A turn that reaches its
round cap is not one of them: its last model call may call no tool, and what it
answers is the answer (`TurnOutcome.roundCap()` says so).

For an answer the program goes on with rather than prints, name a type: the
answer comes back as a value of it, a record or a simple class of strings,
numbers, booleans, enums and lists.

```java
record CityTime(String city, String time, boolean daylight) { }

CityTime tokyo = loop.ask(conversation, "What time is it in Tokyo?", CityTime.class);
```

The model still uses its tools first, then gives the answer through a tool
whose parameters are the type's schema ([The answer as a value](./levels.md#the-answer-as-a-value)).

Streaming, approvals,
skills and sub-agents are the next steps — see `agents/demo/mc-agent-loop-demo`
and, for sessions, [embedding the runtime](./embedding.md). Which builder fits
which program — a loop, sessions, one installation, Spring Boot — is on
[Entry points](./entry-points.md).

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
