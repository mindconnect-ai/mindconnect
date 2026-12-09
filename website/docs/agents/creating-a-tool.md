---
title: Creating a tool
sidebar_position: 5
---

# Creating a tool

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

A tool shipped as a module, for any installation, contributes two things: a
`Tool` (what runs) and a `ToolFactory` (how the runtime discovers and builds
it). Factories are found at startup via the Java `ServiceLoader`, so **no
central registry edit is needed** — drop the module on the classpath and the
tool shows up. The rest of this page is about that path.

(For *dynamic bundles* — many tools from one source, like an MCP server —
there is a second SPI, [`MultiToolProvider`](#many-tools-from-one-source-multitoolprovider);
the Gmail and workflow tools use it. The main part of this page covers the
single-tool `ToolFactory` path.)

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
public interface ToolFactory {
    static ToolFactory of(Tool tool) { … }      // a factory that always returns this tool
    String name();                              // the tool name this factory owns
    default String group() { return "general"; } // catalog rubric
    default void bind(ToolEnvironment env) {}   // grab dependencies once at startup
    default boolean isAvailable() { return true; } // disable when config is missing
    default String unavailableBecause() { … }   // why not, shown where the tool is listed
    default Map<String, Object> overridesSchema() { return Map.of(); } // per-agent config knobs
    default Optional<ConnectionSpec> connectionSpec() { return Optional.empty(); } // see below
    Tool create(ToolBinding binding, Optional<ToolCallScope> caller);
}
```

`group()` decides where the tool appears in the Admin UI catalog and in the
chat's tool picker. `overridesSchema()` describes the keys
an agent may set in its tool binding's `overrides` map (e.g. `baseDir`) so the
UI can render a form for them.

`create` gets the agent's `ToolBinding` for this tool — the same type an
`AgentDefinition` lists in `tools()` (`mc-agent-loop-api`). Besides `name()`
and `deferred()` it reads what the agent set for the tool:
`binding.overrides()` (the agent's configuration, an empty map when it set
none), `binding.description()` (an `Optional` of the agent's own text),
`binding.needsApproval()` and `binding.maxResultChars()` (an `OptionalInt`).
A factory usually reads only `overrides()`; the registry already applies the
description, the alias, pinned and required parameters around the tool it
returns.

```java
@Override
public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
    String baseDir = binding.overrides().get("baseDir") instanceof String dir ? dir : defaultBaseDir;
    return new MyFileTool(Path.of(baseDir));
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

### 2. The factory

```java
package com.example.tools.wordcount;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import java.util.Optional;

public final class WordCountToolFactory implements ToolFactory {

    @Override public String name() { return WordCountTool.NAME; }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new WordCountTool();
    }
}
```

### 3. Register it (the service-loader file)

Create a file at:

```
src/main/resources/META-INF/services/ai.mindconnect.agent.tool.port.out.ToolFactory
```

containing the fully-qualified factory class name (one per line):

```text
com.example.tools.wordcount.WordCountToolFactory
```

That's it. On startup the runtime loads every `ToolFactory`, and `word_count`
becomes available to any agent that lists it.

## One tool, several uses: names, fixed and required parameters

An agent can use one tool under a name of its own, with parameters fixed in advance, with
parameters made required, and with a description of its own — the tool itself stays as it is. The
agent says so in its `ToolBinding`s:

```java
AgentDefinition clerk = AgentDefinition.builder()
        .name("clerk")
        .description("Finds contracts and invoices.")
        .instructions("Answer from what the searches return, in one sentence.")
        .model("gpt-6-luna")
        .toolBindings(
                ToolBinding.of("search_contracts").forTool("search_archive")
                        .withFixedParameter("collection", "contracts")
                        .withDescription("Searches the company's contracts."),
                ToolBinding.of("search_invoices").forTool("search_archive")
                        .withFixedParameter("collection", "invoices")
                        .withRequiredParameter("year"))
        .build();
```

| Method | What the model sees | What the tool gets |
| --- | --- | --- |
| `forTool("search_archive")` | the tool under the binding's name, `search_contracts` | the call, as `search_archive` |
| `withFixedParameter("collection", "contracts")` | no `collection` parameter | `collection = contracts`, whatever the model sent |
| `withRequiredParameter("year")` | `year` among the required parameters | nothing, when a call leaves `year` out: the model reads that it is required and calls again |
| `withDescription("…")` | this description in place of the tool's | — |
| `withNeedsApproval(true)` | — | the call only after a person approved it |
| `withMaxResultChars(2000)` | a long result 2000 characters at a time, the rest with `fetch_tool_result` | — |

`tool()`, `fixedParameters()` and `requiredParameters()` read them back. They are stored under
the binding's `overrides` (`tool`, `fixedParameters`, `requiredParameters`; `params` and
`requiredParams` from before @mc.version@ are still read), so an agent written as JSON reads the same. `tools("a", "b")` and
`toolBindings(…)` on `AgentDefinition.builder()` each set all of an agent's tools: a plain tool beside configured ones is
`ToolBinding.of("glob")` in the same list.

The name, the fixed and required parameters and the description take effect on every level, with the
same wrappers (`BoundToolResolver` in `mc-agent-loop`): where a tool is made for the agent from the
**tool registry** — in an installation (`ManagementRuntimeBuilder`, the Spring starters, the Admin UI)
and in a session runtime with the tool registry plugin — and for the tools a loop (`AgentLoopBuilder`)
or a `SessionRuntimeBuilder` is handed (`tool(…)`, `toolResolver(…)`, `mcpServer(…)`, `builtInTools(…)`).
They shape the tools a loop or a session brings of its own the same way — the skill tool and the sub-agent
tools, in a session also `fetch_tool_result`, `tool_search`, `view_attachment` and `ask_user`: an alias
replaces the tool's name in the offer (its own name stays only where a binding names it too), and a call under
the alias runs the tool and carries it (`ToolCall.tool()`), in the history too. Permission rules and
remembered approvals name the tool, never an alias ([who may call a tool](./embedding.md#which-calls-ask)).
A binding of such a tool offers
nothing while there is nothing to call — `run_agent` without sub-agents, `skill` without skills — and fails
nothing.
Where the tools handed to the builder are the whole truth — a loop, or a session runtime without the
tool registry plugin — a binding that renames, fixes, requires or describes a tool there is not fails:
the loop's `build()`, or in a session the agent's first turn, where every source of tools is known; the
message names the binding and the tools there are. Where a tool registry decides which tools there are —
an installation, or a session runtime with the tool registry plugin — a missing tool never fails a turn,
whatever its binding says: a tool the installation switched off (`tools.disabled`, an extension switched
off in the namespace) is left out of the offer with one info line per agent and tool, and a tool no source
of the runtime provides at all (a typo, a module not deployed) with one warning per agent and tool; the
agent runs with the tools there are. A binding by name alone still picks any tool — one of an MCP server, say. A loop does
not page results, so `withMaxResultChars` takes effect in a session with `ToolResultPlugin` and in an
installation; on a loop it fails `build()`. `ToolBindingAgentLoopDemo` in `mc-agent-loop-demo` runs the snippet on a loop;
`ToolBindingDemo` in `mc-agent-management-demo` runs the snippet above and prints what the model is offered and what the tool gets.

## A tool that changes things

A tool that only reads — `word_count`, a search, a lookup — keeps the default and
runs unasked. A tool that changes something outside the conversation — runs a
command, writes or deletes a file, sends a mail, creates an appointment, starts a
process — says so, and a call of it then waits for a person's approval unless a
permission rule allows it or the program chose `permissionMode(PermissionMode.ALLOW)` (the whole
decision is on [embedding](./embedding.md#which-calls-ask)):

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
- a `MultiToolProvider` whose tools differ: wrap the ones that change things in its
  `create(…)` with `Tool.needingApproval(tool)`, as the mail and calendar tools do.

A tool that wraps another — to rename it, pin parameters, add a description — forwards
`needsApproval()` to the wrapped tool; the architecture tests check every wrapper in the
code base does (`ToolWrapperTest`). An agent's binding can still make any tool ask
(`needsApproval` on the binding), but never make a changing tool run unasked: that takes a rule.

## Using dependencies

A tool rarely lives in isolation — it usually needs a repository, an HTTP
client, an API key, or a base directory. The factory pulls exactly what it
needs from the `ToolEnvironment` in `bind(...)`, and reports `isAvailable()`
based on whether those dependencies are present:

```java
public final class TodoReadToolFactory implements ToolFactory {

    private TodoListService service;

    @Override public String name() { return TodoReadTool.NAME; }

    @Override
    public void bind(ToolEnvironment env) {
        this.service = env.get(TodoListService.class).orElse(null);
    }

    @Override
    public boolean isAvailable() { return service != null; }

    @Override
    public String unavailableBecause() { return "the runtime has no TodoListService; TodoPlugin installs it"; }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        return new TodoReadTool(service, caller.flatMap(ToolCallScope::sessionId).orElse(null));
    }
}
```

`ToolEnvironment` is a typed lookup the host application populates with whatever
it wants to expose to tools:

```java
env.get(MyService.class);        // Optional<MyService>
env.require(MyService.class);    // throws if missing
env.getString("api-key");        // Optional<String>
env.requireString("base-dir");   // throws if missing
```

A factory should request **only** what it uses — there is no shared
god-context. If a required value is missing, return `false` from
`isAvailable()` and the tool is quietly left out instead of crashing the agent.

## A value per user: read it per call

Some values cannot be configured once for everybody: a user may bring their
own key for a service. Such a value is a `${VAR}` like any other and comes
from the `EnvVarResolver` chain — the user's own variable first, then the
namespace's, then the process's. Ask for it *per call*, never at `bind` time:
a resolver answers for whoever the current call runs for, so a value captured
in a field would be the first caller's.

```java
MailAccount account = MailAccount.from(env.require(EnvVarResolver.class));   // per call
```

`isAvailable()` is the wrong place for "has this user configured it?": it is
decided once, at bind time, for the whole installation, and the first user to
sign in would decide it for everybody. Register the tool either way and return
an error result that says which variable is missing and where to put it — the
user reads it in the chat and can act on it.

## Running on the user's own account: `connectionSpec()`

A variable is right when an operator could set the value once for everybody.
A **mailbox** is not: it is one account per person, and a person may have two.
That is what a *connection* is.

Declare what has to be connected, and how a user comes by it:

```java
@Override
public Optional<ConnectionSpec> connectionSpec() {
    return Optional.of(ConnectionSpec.form("email", "Mailbox", Schema.object()
            .prop("host",     Schema.string().description("Your IMAP server, e.g. imap.gmail.com"))
            .prop("port",     Schema.integer().defaultValue(993))
            .prop("user",     Schema.string())
            .prop("password", Schema.string().format(Schema.Format.PASSWORD))
            .require("host", "user", "password"))
        .description("The mailbox the email tools read.")
        .allowingSeveral());
}
```

That declaration is the whole user interface. The **Connections** tab on the
profile renders the card and the form from it, the sign-in check turns it into
a notification, and `Format.PASSWORD` decides what is encrypted at rest and
never shown again. A tool ships no screen and needs no dependency on the Admin
UI — which is what lets a tool module live in another repository.

For a service with a real sign-in, declare that way too — both can sit on one
card, "Connect with Google" beside "Add manually":

```java
ConnectionSpec.form("microsoft", "Microsoft", schema())
        .acquire(Acquisition.OAuth.of("ms-graph", "Mail.Read", "Calendars.ReadWrite", "offline_access"));
```

`"ms-graph"` names an **app registration** the installation holds, not the
connection: the operator registers it once, every user signs in to their own
account through it, and the token is renewed on its way to a tool. Ask for
`offline_access` (or its equivalent) or there will be no refresh token and the
connection dies at the first expiry.

`provider` (`"email"`) is **not** the tool group. Three bundles — mail,
calendar, files — can share one `"microsoft"` connection, and keeping the two
apart is what makes that possible.

### Getting the connection: `ConnectedTool`

The tool is *handed* the account rather than looking it up:

```java
public final class ListMessagesTool implements ConnectedTool {

    @Override
    public ToolOutput execute(ToolCall call, BoundConnections connections) {
        ToolConnection account = connections.one();
        String host = account.value("host");          // settings and secrets alike
        String password = account.value("password");
        ...
    }
}
```

A decorator around the tool does four things, once, so no tool repeats them:

1. puts an `account` parameter into the schema — an **enum of exactly this
   user's connections** — or leaves it out when there is nothing to choose;
2. takes that parameter back out of the arguments;
3. resolves it: the named connection, else the user's default;
4. answers a call that has no usable account **without entering the tool**,
   with the sentence that says where to attach one.

A tool with two ends declares two parameters and reads them by name:

```java
ConnectionSpec.form("calendar", "Calendar", schema)
        .params(ConnectionParam.of("from", "calendar"), ConnectionParam.of("to", "calendar"));
// connections.get("from"), connections.get("to")
```

### Several accounts, and how an agent pins one

A user with two mailboxes sees `account: "privat" | "arbeit"` and says which
one they mean. An agent can settle it instead, with the mechanism that already
exists for carrying one tool twice:

```json
"tools": [
  { "name": "email_work_list_messages",
    "overrides": { "tool": "email_list_messages", "fixedParameters": { "account": "arbeit" } } }
]
```

`AliasTool` gives it its own name, `PinnedParamsTool` fixes the account and
takes it out of the schema. Note that a connection key is **personal**: pin one
only in an agent that belongs to one person, never in a definition several
people share.

That is also exactly what a user does for themselves on the
[My tools](./admin-ui/index.md#my-tools) tab — `UserToolSource` derives the same
two overrides from *their* connections, and the runtime applies them to the
agent they are chatting with. A tool does nothing to support it.

## Who the tool works for

`create(ToolBinding, Optional<ToolCallScope>)` runs once per tool resolution, so
a tool is made for the call it serves and keeps what it needs from the caller
in its constructor; a tool never asks the thread who is calling. The
`ToolCallScope` carries the user, the session, the agent and the session's
directories — useful for tools whose state is per-conversation (the todo list
above passes the session id into the tool).

The caller is **empty** where nobody calls in particular: a bare agent loop,
the tool catalog reading a description. A tool that needs no user — bash, the
file tools, web search — works the same either way; a file tool then works
below its configured base directory (`defaultBaseDir` in the environment). A
tool that cannot work for nobody says so in its result, or a provider returns
`Optional.empty()` and the tool is not offered.

### Asking, delegating

`execute` returns a `ToolOutput`: `ToolOutput.ok(text)` or
`ToolOutput.failed(text)` for a result, `ToolOutput.interrupt(kind, details)`
when the tool has a question for somebody outside: the question becomes a
message of the turn, the call stays open — the calls beside it run on — and the
answer is its result, without the tool being called again
([what a call asks](./embedding.md#tools-that-need-an-approval)). And `ToolOutput.delegate(new AgentTask(agent, task))` to hand the
call to other agents, whose answers become its result.

### Times: the user's zone, not the server's

A tool that reads or writes a local time — "16:16", "2026-09-22" — asks for
the zone of the user the call runs for, never `ZoneId.systemDefault()`: the
server often runs in UTC, and a train at 16:16 in Zurich would otherwise be
booked two hours late. Take the resolver in `bind`, ask it in `execute`, so a
zone the user changes on their profile page applies to the next call:

```java
private UserTimeZone zones = UserTimeZone.system();

@Override public void bind(ToolEnvironment env) {
    zones = UserTimeZone.of(env);            // the host's resolver, the JVM's zone without one
}

@Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
    UserId user = caller.flatMap(ToolCallScope::userId).orElse(null);
    return new MyTool(() -> zones.zoneOf(user));
}
```

Show times back in the same zone, so the model reads what it wrote. The
system prompt already tells the model which zone that is (see
[the user's time zone](./prompt-renderer.md#the-users-time-zone)).

## Many tools from one source: `MultiToolProvider`

`ToolFactory` is strictly 1:1 with a tool name. When one source contributes
**several** tools — an MCP-server bundle sharing one connection
(`gmail_search_messages`, `gmail_read_message`, …), or a dynamic set that
changes at runtime (one tool per persisted workflow) — implement the second
SPI instead:

```java
public interface MultiToolProvider {
    Set<String> toolNames();                    // what this provider serves *right now*
    default String group() { return "general"; } // rubric + name prefix convention
    default void bind(ToolEnvironment env) {}
    default boolean isAvailable() { return true; } // false hides the whole bundle
    Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller);
}
```

The lifecycle mirrors `ToolFactory` (no-arg constructor → `bind` →
`isAvailable` → `create` per resolution), and registration is the same
ServiceLoader mechanism with
`META-INF/services/ai.mindconnect.agent.tool.port.out.MultiToolProvider`.

**`bind` runs off the startup path, after the host is up.** A provider may have to reach outside the
process — spawn a container, ask a remote catalog — and that is no reason for
an application to wait. The registry starts every provider's `bind` on its own
virtual thread and gives the first round a couple of hundred milliseconds
before it carries on, which is plenty for the in-process providers and not
enough for the others. Whoever misses that window joins the catalog the moment
`isAvailable()` turns true; `toolNames()` and `isAvailable()` are asked live on
every lookup, so nothing has to be told. A `bind` that throws, or one that
leaves the provider unavailable, is tried again a few times over about a
minute — the case worth catching is a container runtime that starts alongside
the application rather than before it. Two consequences for a provider author:
`bind` may run concurrently with the first lookups, so publish your state
safely, and it may run more than once, so make it repeatable. `ToolRegistryPlugin` starts the warm-up
when the runtime starts. A host that starts in phases can take it into its own
hands: with `ToolRegistryPlugin.WARM_UP_AT_START` (`tools.warm-up-at-start`) set
to `false` it calls `warmUp()` itself — the Spring runtime does that when the
context is refreshed, so a provider asking the container for a service never
queues behind the container's own startup.

Two things are specific to providers:

- **`toolNames()` and `isAvailable()` are consulted on every lookup** (catalog,
  admin-UI dropdown, name resolution), so a provider backed by mutable data
  re-reads its source there instead of caching in `bind` — keep both cheap (an
  in-memory map or a directory listing, not a network round-trip, and
  certainly not a health check). A provider that throws from `isAvailable()`
  is taken as unavailable and logged, rather than failing the lookup for
  everyone else.
- **`group()` doubles as the name namespace**: by convention a provider's tool
  names compose as `group() + "_" + localName` — group `workflow`, workflow
  `pipeline` → tool `workflow_pipeline`; group `gmail` →
  `gmail_search_messages`.

`create` returns `Optional.empty()` for names it doesn't serve; the registry
then asks the next provider. `isAvailable() == false` (e.g. credentials
missing) makes the entire bundle disappear.

## Checklist

1. Implement `Tool` — `definition` and `execute`.
2. Implement `ToolFactory` — return your tool from `create(...)`; pull
   dependencies in `bind(...)`. (Several tools from one source? Implement
   `MultiToolProvider` instead.)
3. Add `META-INF/services/ai.mindconnect.agent.tool.port.out.ToolFactory` (or
   `…tool.port.out.MultiToolProvider`) with the class name.
4. Needs something only the user can supply? Read a value
   [per call](#a-value-per-user-read-it-per-call); declare a whole account
   with [`connectionSpec()`](#running-on-the-users-own-account-connectionspec).
5. Test it without a model: [`ScriptedModel`](./embedding.md#testing-an-agent-without-a-model)
   makes the model call the tool and checks what the model read back.
6. Put the module on the agent runtime's classpath.

The new tool now appears in the **[Tools](./admin-ui/tools.md)** catalogue and can be
assigned to any agent.
