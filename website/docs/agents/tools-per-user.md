---
title: Tools per user and credentials
description: A tool switched on for one user, one tool under several names with fixed parameters, values each user sets, a user's own accounts (connectionSpec), and many tools from one source.
---

# Tools per user and credentials

Demos: `UserToolDemo` and `ToolBindingDemo` in `agents/demo/mc-agent-management-demo`.

Needs: [`mc-agent-management-bundle`](./dependencies.md#the-bundles).

How a tool is written is on [Tools](./tools.md); this page is about what differs from one user, one
agent or one account to the next.

## A tool switched on for one user

In an installation ([Many users and namespaces](./many-users.md)) a tool from the registry can be
switched on for one user alone, without any agent naming it. From `UserToolDemo`:

```java
try (LocalManagementRuntime runtime = runtime(data)) {
    // Users add only the tools their namespace lets them add; order_status is none of the readers allowed by default.
    runtime.in(Scope.system(acme)).get(ToolSettingsService.class)
            .updateToolSettings("order_status", ToolSettings.none().withUsersMayAdd(true));
    orderStatus = runtime.in(anna).ownToolService().create(NewUserTool.of("order_status")).id();
    System.out.println("1. order_status switched on for anna, not for bob");
    System.out.println("   anna: " + ask(runtime, anna, assistant, question));
    System.out.println("   bob:  " + ask(runtime, bob, assistant, question));
}
```

The choice is stored with the user; `setEnabled(id, false)` switches it off again. In the Admin UI
a user does the same on the [My tools](./admin-ui/index.md#my-tools) tab.

A user adds only tools the namespace lets users add (`UserToolPolicy`): what the tool settings say
(`ToolSettings.usersMayAdd`, **Users may add** in the Admin UI, `ToolSettingsService` in a program; every user of
the namespace reads them, its managers change them), else the read-only
`UserToolPolicy.DEFAULT`. A row for any other tool stays stored but is left out of the chats; laid
over a tool the agent already lists, a user's row still renames, pins or tightens it. A program that
decides otherwise provides its own `UserToolPolicy` service.

## One tool, several uses: names, fixed and required parameters

An agent can use one tool under a name of its own, with parameters fixed or made required. From
`ToolBindingDemo`:

```java
static final AgentDefinition CLERK = AgentDefinition.of("clerk", "gpt-6-luna")
        .withDescription("Finds contracts and invoices.")
        .withInstructions("Answer from what the searches return, in one sentence.")
        .withToolBindings(
                ToolBinding.of("search_contracts").forTool("search_archive")
                        .withFixedParameter("collection", "contracts")
                        .withDescription("Searches the company's contracts."),
                ToolBinding.of("search_invoices").forTool("search_archive")
                        .withFixedParameter("collection", "invoices")
                        .withRequiredParameter("year"));
```

- The model sees `search_invoices` without a `collection` parameter and with `year` required; the
  tool gets the call as `search_archive` with `collection = invoices`.
- `withNeedsApproval(true)` makes a call wait for a person; `withMaxResultChars(2000)` hands over a
  long result in [pages](./memory.md#related-how-much-of-a-tool-result-the-model-reads) (not on a bare loop).
- The JSON keys are in [Agent definition JSON](./agent-json.md#a-tool-under-another-name-with-fixed-and-required-parameters);
  what each level does with a binding to a missing tool is in [Capabilities](./capabilities.md#tool-bindings).

## A value per user: read it per call

A value such as a user's own API key is a `${VAR}` and comes from the `EnvVarResolver` chain: the
user's variable first, then the namespace's, then the process's
([Environment variables](./environment-variables.md)). Take the resolver in `bind`, but ask it
**in every call**: it answers for whoever the call runs for, so a value kept in a field would be the
first caller's. Do not use `isAvailable()` for "has this user set it?" — it is decided once for the
whole installation. Return an error result that names the missing variable instead.

## Running on the user's own account: `connectionSpec()`

A mailbox is one account per person, and a person may have two: that is a *connection*. The tool
declares what has to be connected (excerpt from `MailAccount` in `mc-mail-imap`):

```java
public static ConnectionSpec connectionSpec() {
    return ConnectionSpec.form(PROVIDER, "Mailbox", schema())
            .description("A mailbox the email tools read, over IMAP or POP3, and send through over SMTP. "
                    + "Connect two and you can have one tool per mailbox.")
            .icon("mail")
            .allowingSeveral();
}
```

This is the whole user interface: the **Connections** tab renders the form from the schema, and
fields with `Schema.Format.PASSWORD` are stored encrypted and never shown again. A tool ships no
screen and does not depend on the Admin UI.

- A service with a real sign-in adds `.acquire(Acquisition.OAuth.of("ms-graph", "Mail.Read", …,
  "offline_access"))`. `"ms-graph"` names an app registration the operator sets up once; every user
  signs in to their own account through it. Without `offline_access` there is no refresh token.
- The provider (`"email"`) is not the tool group: mail, calendar and files tools can share one
  `"microsoft"` connection.

### Getting the connection: `ConnectedTool`

The tool is handed the account instead of looking it up (excerpt from `mc-agent-tool-api`):

```java
public interface ConnectedTool extends Tool {

    /** The tool's work, on the accounts this call was pointed at; the call no longer names them. */
    ToolOutput execute(ToolCall call, BoundConnections connections);
```

`connections.one()` returns the account, and `value("host")` reads settings and secrets alike
(`MailAccount.from(connection)` does it for the mail tools). The registry wraps the tool once, so
no tool repeats this: it adds an `account` parameter listing exactly this user's connections (or
none when there is nothing to choose), resolves it to the named connection or the user's default,
and answers a call without a usable account itself, saying where to attach one. A tool with two
ends declares two parameters with `.params(ConnectionParam.of("from", "calendar"),
ConnectionParam.of("to", "calendar"))` and reads `connections.get("from")`.

### Several accounts

A user with two mailboxes sees `account: "privat" | "arbeit"`. An agent can pin one with the same
overrides as above:

```json
"tools": [
  { "name": "mail_list_work",
    "overrides": { "tool": "mail_list", "fixedParameters": { "account": "arbeit" } } }
]
```

A connection key is personal: pin it only in an agent that belongs to one person. The
[My tools](./admin-ui/index.md#my-tools) tab does exactly this for a user's own connections.

## Who the tool works for, and in which time zone

`create(ToolRequest)` runs for every call, so a tool keeps what it
needs from the caller (`request.caller()`: user, session, agent, directories) and never asks the thread. A tool that
shows local times asks for the user's zone, never `ZoneId.systemDefault()` (excerpt from
`CurrentDateTimeToolFactory`):

```java
@Override public void bind(ToolEnvironment env) { this.userTimeZone = UserTimeZone.of(env); }

@Override public Optional<Tool> create(ToolRequest request) {
    UserTimeZone resolver = userTimeZone;
    return Optional.of(new CurrentDateTimeTool(Clock.systemUTC(),
            () -> resolver.zoneOf(request.caller().flatMap(ToolCallScope::userId).orElse(null))));
}
```

The caller is empty where nobody calls in particular (a bare loop, the catalog reading a
description); a tool that needs a user then says so in its result, or its provider returns
`Optional.empty()` and it is not offered. Where the zone comes from is in
[the user's time zone](./prompt-renderer.md#the-users-time-zone). A tool that has to ask a person
returns `ToolOutput.interrupt(…)` ([Approvals and questions](./approvals.md#tools-that-need-an-approval));
one that hands the call to other agents returns `ToolOutput.delegate(new AgentTask(agentName, task, null, false, false))` — the agent, the task,
the sub-agent session's name (`null`: a made-up one), whether it continues that session, and whether it
runs in the background.

## Many tools from one source

A `ToolProvider` serves one tool name or several. A source of several tools — an MCP bundle
sharing one connection, or one tool per stored workflow — names them all (excerpt):

```java
public interface ToolProvider {
    Set<String> toolNames();
    default String group() { return ToolProvider.DEFAULT_GROUP; }
    default Optional<String> subgroup(String toolName) { return Optional.empty(); }
    default void bind(ToolEnvironment env) {}
    default boolean isAvailable() { return true; }
    Optional<Tool> create(ToolRequest request);   // request.toolName() says which
}
```

It registers in `META-INF/services/ai.mindconnect.agent.tool.port.out.ToolProvider` like a
provider of one tool. What to keep in mind:

- `toolNames()` and `isAvailable()` are asked on every lookup, so read the source there and keep
  them cheap (no network). `isAvailable() == false`, or an exception from it, hides the whole bundle.
- `bind` runs on its own virtual thread after startup and is retried for about a minute when it
  fails, so it may run alongside the first lookups and more than once. It begins when the runtime
  starts (`tools.warm-up-at-start`, on unless set); a host whose own services the tools use installs
  the runtime first and starts it once they are up, as the Spring starter does.
- Tool names are `group() + "_" + localName` by convention (`gmail_search_emails`); `create`
  returns `Optional.empty()` for a name it does not serve.
