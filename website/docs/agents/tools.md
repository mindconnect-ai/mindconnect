---
title: Tools
description: Give an agent tools — annotated methods, Tool.of, the shipped tools — and write a tool module of your own with the ToolProvider SPI.
---

# Tools

Demos: `SessionDemo` and `ToolboxDemo` in `agents/demo/mc-agent-session-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

A tool is a function the LLM can call. In one's own program the usual way is
to write it in place and hand it to the builder's `tool(…)`:

- `Tool.of(name, description, schema, arguments -> …)`, a function from the
  arguments to the text the model reads;
- or an annotated method: `@ToolMethod` on a method, handed over as
  `MethodTool.of(obj::method)`, or every `@ToolMethod` of an object at once
  with `MethodToolResolver.of(obj)` (module `mc-agent-loop-tool-annotation`,
  package `ai.mindconnect.agent.loop.tool.annotation`).

In Spring a `Tool` bean or a bean with a `@ToolMethod` is enough; the
[Spring starter](./spring-starter.md) reads it. A tool that changes things
asks first: `@ToolMethod(needsApproval = true)`, or `Tool.needingApproval(tool)`
for a `Tool`.

## An annotated method

From `SessionDemo` ([Quickstart](./quickstart.md) shows it whole): the method's name and its
parameters' descriptions are what the model reads, and the agent is offered the tools it names.

```java
static final class Warehouse {

    private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

    @ToolMethod(name = "in_stock", description = "How many pieces of an item are in stock.")
    int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
        return stock.getOrDefault(item, 0);
    }
}
```

```java
AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
    .withDescription("Knows the warehouse.")
    .withInstructions("You answer questions about the warehouse in one sentence. Use the tools.")
    .withTools("in_stock");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    .tool(MethodTool.of(new Warehouse()::inStock))
```

An agent is offered only the tools it names, so a tool handed to `tool(…)` that no agent names would
be left out without a word; the builder logs one warning at the first turn naming such tools
(`UnnamedToolWarning`), with the `withTools(…)` line that fixes it.

## The shipped tools

`builtInTools(BuiltInTools.in(workspace))` brings our tools — bash, files, web — working below a
directory; an agent is offered the ones it names. What a tool reads is a setting:
`setting(WebSearchToolFactory.API_KEY, key)`, without which `web_search` is not offered. From
`ToolboxDemo`, which also hands over `ask_user` and reads a skill and a sub-agent from directories:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    .builtInTools(BuiltInTools.in(workspace))
    .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
    .tool(new AskUserTool())
    .skillDirectory(resource("skills"))
    .agentDirectory(resource("agents"))
    .permissionRule(PermissionRule.ask("bash"))
    .build();
```

`bash` and `file_write` change things, so a call of them asks first unless a rule allows it
([Approvals and questions](./approvals.md)). Every tool that ships, what it needs and whether it asks:
[Built-in tools](./built-in-tools.md). Tools per user, credentials, and one tool under several names:
[Tools per user and credentials](./tools-per-user.md).

## A tool module

A tool shipped as a module, for any installation, contributes two things: a
`Tool` (what runs) and a `ToolProvider` (how the runtime discovers and builds
it). Providers are found at startup via the Java `ServiceLoader`, so **no
central registry edit is needed** — drop the module on the classpath and the
tool shows up. The rest of this page is about that path. A provider names one
tool or several: many tools from one source, like the tools of an MCP server,
come from one provider too ([Many tools from one source](./tools-per-user.md#many-tools-from-one-source)).

## The two interfaces

A tool is the agent loop's `Tool` (`mc-agent-loop-api`), the same interface a
tool written for a bare loop implements; a tool module depends on
`mc-agent-tool-api`, which brings it along.

```java
public interface Tool {
    ToolDefinition definition();                // name, description, JSON Schema of the arguments
    ToolOutput execute(ToolCall call);          // a result, a question, or a hand-over to agents
    default boolean needsApproval() { return false; } // true: it changes things, a call asks first
}
```

```java
public interface ToolProvider {
    static ToolProvider of(Tool tool) { … }     // a provider that always returns this tool
    Set<String> toolNames();                    // the tool names this provider serves, asked live
    default String group() { return "general"; } // catalog rubric
    default Optional<String> subgroup(String toolName) { return Optional.empty(); } // e.g. the MCP server
    default void bind(ToolEnvironment env) {}   // grab dependencies once at startup
    default boolean isAvailable() { return true; } // disable when config is missing
    default String unavailableBecause() { … }   // why not, shown where the tool is listed
    default Optional<Schema> overridesSchema(String toolName) { return Optional.empty(); } // per-agent config knobs
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); } // the user's own account
    default Set<String> connectionProviders(String toolName) { return Set.of(); }  // accounts other providers declare
    default Optional<ConnectionTester> connectionTester() { return Optional.empty(); } // the test button
    default void releaseSession(SessionId sessionId) {} // let go of what is held for a session
    Optional<Tool> create(ToolRequest request); // empty: no tool for this request
}
```

The last four are in [Testing a connection](#testing-a-connection-and-more-of-toolprovider).

`group()` decides where the tool appears in the Admin UI catalog and in the
chat's tool picker. `overridesSchema(toolName)` describes the keys
an agent may set in its tool binding's `overrides` map (e.g. `baseDir`) so the
UI can render a form for them.

`create` gets a `ToolRequest`: `request.toolName()`, the agent's `ToolBinding` for this tool
(`request.binding()`) — the same type an `AgentDefinition` lists in `tools()`
(`mc-agent-loop-api`) — and whose call it is (`request.caller()`, an `Optional<ToolCallScope>`,
empty where nobody calls in particular, such as a catalog). Besides `name()`
and `deferred()` the binding says what the agent set for the tool:
`binding.overrides()` (the agent's configuration, an empty map when it set
none), `binding.description()` (an `Optional` of the agent's own text),
`binding.needsApproval()` and `binding.maxResultChars()` (an `OptionalInt`).
A provider usually reads only `overrides()`; the registry already applies the
description, the alias, pinned and required parameters around the tool it
returns.

```java
@Override
public Optional<Tool> create(ToolRequest request) {
    String baseDir = request.binding().overrides().get("baseDir") instanceof String dir ? dir : defaultBaseDir;
    return Optional.of(new MyFileTool(Path.of(baseDir)));
}
```

## Example: a `word_count` tool

A minimal tool that counts the words in a string. Two classes plus one
service-loader file.

### 1. The tool

```java
package com.example.tools.wordcount;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.schema.Schema;

public final class WordCountTool implements Tool {

    public static final String NAME = "word_count";

    @Override
    public ToolDefinition definition() {
        return ToolDefinition.of(NAME, "Count the number of words in a piece of text.", Schema.object()
                .prop("text", Schema.string().description("The text whose words should be counted."))
                .require("text"));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        String text = (String) call.arguments().getOrDefault("text", "");
        int words = text.isBlank() ? 0 : text.trim().split("\\s+").length;
        return ToolOutput.ok("Word count: " + words);
    }
}
```

### 2. The provider

```java
package com.example.tools.wordcount;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import java.util.Optional;
import java.util.Set;

public final class WordCountToolProvider implements ToolProvider {

    @Override public Set<String> toolNames() { return Set.of(WordCountTool.NAME); }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new WordCountTool());
    }
}
```

### 3. Register it (the service-loader file)

Create a file at:

```
src/main/resources/META-INF/services/ai.mindconnect.agent.tool.port.out.ToolProvider
```

containing the fully-qualified provider class name (one per line):

```text
com.example.tools.wordcount.WordCountToolProvider
```

That's it. On startup the runtime loads every `ToolProvider`, and `word_count`
becomes available to any agent that lists it.

## A tool that changes things

A tool that only reads — `word_count`, a search, a lookup — keeps the default and
runs unasked. A tool that changes something outside the conversation — runs a
command, writes or deletes a file, sends a mail, creates an appointment, starts a
process — says so, and a call of it then waits for a person's approval unless a
permission rule allows it or the program chose `permissionMode(PermissionMode.ALLOW)` (the whole
decision is on [Approvals and questions](./approvals.md#which-calls-ask)):

```java
public final class DeployTool implements Tool {

    /** Deploys: changes what runs in production. */
    @Override
    public boolean needsApproval() {
        return true;
    }
    // definition() and execute(…) as above
}
```

The same for the other ways a tool is made:

- a plain function: `Tool.needingApproval(Tool.of("deploy", "Deploys.", schema, args -> deploy(args)))`;
- an annotated method: `@ToolMethod(value = "Deploys a version.", needsApproval = true)`;
- a `ToolProvider` of several tools that differ: wrap the ones that change things in its
  `create(…)` with `Tool.needingApproval(tool)`, as the mail and calendar tools do.

A tool that wraps another — to rename it, pin parameters, add a description — forwards
`needsApproval()` to the wrapped tool; the architecture tests check every wrapper in the
code base does (`ToolWrapperTest`). An agent's binding can still make any tool ask
(`needsApproval` on the binding), but never make a changing tool run unasked: that takes a rule.

## Using dependencies

A tool rarely lives in isolation — it usually needs a repository, an HTTP
client, an API key, or a base directory. The provider pulls exactly what it
needs from the `ToolEnvironment` in `bind(...)`, and reports `isAvailable()`
based on whether those dependencies are present:

```java
public final class TodoReadToolProvider implements ToolProvider {

    private TodoListService service;

    @Override public Set<String> toolNames() { return Set.of(TodoReadTool.NAME); }

    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.find(TodoListService.class).orElse(null);
    }

    @Override
    public boolean isAvailable() { return service != null; }

    @Override
    public String unavailableBecause() { return "the runtime has no TodoListService; TodoPlugin installs it"; }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        return Optional.of(new TodoReadTool(service,
                request.caller().flatMap(ToolCallScope::sessionId).orElse(null)));
    }
}
```

`ToolEnvironment` is a typed lookup the host application populates with whatever
it wants to expose to tools:

```java
env.find(MyService.class);       // Optional<MyService>
env.get(MyService.class);        // throws if missing
env.findString("api-key");       // Optional<String>
env.getString("base-dir");       // throws if missing
```

A value the tool declares as a `Setting` constant of its own is read typed, with its default:
`env.getSetting(Setting<T>)`. A program sets it with the builder's `setting(…)`, a server with the property
`mindconnect.<key>` ([Settings a plugin declares](./plugins.md#settings-a-plugin-declares)). From
`WebSearchToolFactory` (excerpt):

```java
public static final Setting<String> API_KEY = Setting.text("tools.tavily-api-key",
        "the Tavily API key web_search searches with").defaultsTo("").asSecret();

@Override public void bind(ToolEnvironment env) {
    this.apiKey = env.getSetting(API_KEY);
```

For a tool that works on one service, extend `ServiceToolProvider<S>` (`mc-agent-tool-api`) instead of
writing `bind`, `isAvailable` and `unavailableBecause` as above: it holds these three, and the shipped
`TodoReadToolFactory` is written that way — `super(TodoListService.class, "TodoPlugin")`, and `service()`
in `create`.

A provider should request **only** what it uses — there is no shared
god-context. If a required value is missing, return `false` from
`isAvailable()` and the tool is quietly left out instead of crashing the agent.

## Testing a connection, and more of `ToolProvider`

A provider that declares a [`connectionSpec()`](./tools-per-user.md#running-on-the-users-own-account-connectionspec)
may offer `connectionTester()`: a way to try a connection out without a tool call, the test button beside
the form. Without one there is no button. A `ConnectionTester` gets the `ToolConnection` and answers
`ConnectionTest.ok(message)`, `ok(message, account)` or `failed(reason)`; a refusal is an answer, not an
exception. It does the cheapest thing that proves the account works:

```java
@Override
public Optional<ConnectionTester> connectionTester() {
    return Optional.of(connection -> connection.value("apiKey") == null
            ? ConnectionTest.failed("The connection has no API key.")
            : ConnectionTest.ok("Signed in.", connection.label()));
}
```

Three more members matter mostly to a provider of
[many tools from one source](./tools-per-user.md#many-tools-from-one-source), each with a default:

- `Optional<String> subgroup(String toolName)` — a finer rubric within `group()` for a provider that speaks for
  several sources, such as one per MCP server; empty (the default) for none. For display only.
- `void releaseSession(SessionId sessionId)` — lets go of what the provider holds for one session, such as
  a pooled connection or a started container. Called when the session is deleted, not at the end of a
  turn; it may be called more than once.
- `Set<String> connectionProviders(String toolName)` — for a provider without a `connectionSpec()` whose
  tools run on accounts other sources declare, the providers of those accounts, so a screen can say
  whether the user has one. The mail and calendar tools answer this way.

## Checklist

1. Implement `Tool` — `definition` and `execute`.
2. Implement `ToolProvider` — name your tools in `toolNames()`, return one from
   `create(...)`; pull dependencies in `bind(...)`.
3. Add `META-INF/services/ai.mindconnect.agent.tool.port.out.ToolProvider` with the class name.
4. Needs something only the user can supply? Read a value
   [per call](./tools-per-user.md#a-value-per-user-read-it-per-call); declare a whole account
   with [`connectionSpec()`](./tools-per-user.md#running-on-the-users-own-account-connectionspec).
5. Test it without a model: [`ScriptedModel`](./testing.md)
   makes the model call the tool and checks what the model read back.
6. Put the module on the agent runtime's classpath.

The new tool now appears in the **[Tools](./admin-ui/tools.md)** catalogue and can be
assigned to any agent.
