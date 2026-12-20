---
title: Scope and namespaces
description: Reference for the scope a call works in — namespace plus user, the system or nobody — the one ScopeSupplier, home and strict, running code in another scope, what is kept per namespace, and who the caller is in each kind of host.
---

# Scope and namespaces

Demos: `NamespaceDemo`, `UserToolDemo` and `AccessDemo` in `agents/demo/mc-agent-management-demo`.

The types live in `mc-agent-scope`, package `ai.mindconnect.agent.scope`. This page states the model.
How to use it is on [Many users and namespaces](./many-users.md); what a caller may do is on
[Permissions](./permissions.md).

## What a scope is

A `Scope` says who is working where. The **namespace** is the storage partition: every store asks
for it on every call. Who acts is one of three:

| Who | Made with | `user()` | `isSystem()` |
|---|---|---|---|
| A user | `Scope.of(namespace, UserId.of("anna"))` | the user | `false` |
| The system | `Scope.system(namespace)` | `null` | `true` |
| Nobody | `Scope.of(namespace)` | `null` | `false` |

- The system is internal work: a start-up routine, a migration, a job. The access rules let it do
  everything in its namespace. It is said on purpose; a scope without a user is not the system.
- Nobody is an anonymous request. The access rules let it do nothing.
- `Scope.local()` is `Scope.system(Namespace.DEFAULT)`. `Namespace.DEFAULT` is the namespace `local`.
- A scope is a value. `withUser(…)`, `withNamespace(…)` and `withAttribute(key, value)` make a new
  one. `withUser(…)` never keeps the system mark. The attributes are the host's; the runtime ignores them.

## Where the runtime gets the scope

A runtime has one `ScopeSupplier`, a `ThreadBoundScopeSupplier`. `get()` answers with the scope
bound to the calling thread. What happens on a thread with no scope bound depends on how it was made:

| Made with | An unbound thread |
|---|---|
| `ScopeSupplier.withHome(scope)` | works in the home scope |
| `ScopeSupplier.withHome(namespace)` | works as the system of that namespace |
| `ScopeSupplier.local()` | works in `Scope.local()` |
| `ScopeSupplier.strict()` | fails |

A strict supplier throws `IllegalStateException`: ``No scope is bound to thread '<name>' — the entry
point (request filter, task queue worker, start-up routine) did not bind one``. A server is strict: a
forgotten binding fails and does not work in the wrong namespace.

`ManagementRuntimeBuilder` uses `ScopeSupplier.withHome(Scope.local())` and works in every namespace
a call names. `scope(supplier)` replaces it: a strict one still works in every namespace; one with a
home fixes the runtime to the home's namespace, and `in(scope)` for another fails with
`This runtime works in the namespace <home> alone, not in <scope>`.

## Running code in another scope

`runtime.in(scope)` is the runtime acting for one scope on any thread. It binds the scope around
each call, and a handle it opens keeps acting for that caller:

```java
Namespace acme = new Namespace("acme");
UserId anna = UserId.of("anna");

ManagementRuntime asAnna = runtime.in(Scope.of(acme, anna));
AgentId assistant = asAnna.agentManagement().findAgentByName("assistant").orElseThrow().id();
try (ManagedSessionHandle session = asAnna.openSession(assistant)) {
    System.out.println(session.ask("Who do you work for?"));
}

ManagementRuntime asSystem = runtime.in(Scope.system(acme));
List<ManagedSession> everySession = asSystem.sessionManagement().getSessions();
```

`runtime.scopeSupplier()` binds a scope to the calling thread for a body. `runIn` takes a `Runnable`
or a `Supplier`, `callIn` a `Callable`. `runAsSystem` and `callAsSystem` keep the current namespace
and attributes and act as the system. The binding before is back when the body ends:

```java
ScopeSupplier scope = runtime.scopeSupplier();

scope.runIn(Scope.of(acme, anna), () -> {
    System.out.println(runtime.scope());                          // acme/anna
    scope.runAsSystem(() -> System.out.println(runtime.scope())); // acme (system)
});
int sessions = scope.callIn(Scope.system(acme), () -> runtime.sessionManagement().getSessions().size());
```

What crosses threads:

- A thread started while a scope is bound inherits the binding, a platform thread and a virtual one
  alike. So the threads a call starts for its own work — a fresh virtual thread, a task of
  `Executors.newVirtualThreadPerTaskExecutor()` — work where the call does.
- A turn carries its scope in its queued task: namespace, user, the system mark, attributes and the
  token's groups. The worker binds them again, in another process too. A tool call and a
  sub-agent's turn act as the turn that started them.
- On a server the async dispatch that ends a stream is bound to the scope the request was answered in.
- The threads that warm the tools up at the start are handed the scope bound on the thread that starts
  them.

What does not: a thread that was created elsewhere — a pool's thread that exists already, such as
one made at start-up, or the queue's task threads. A binding made later on the submitting thread does
not reach it. Hand such a thread work with `ThreadBoundScopeSupplier.wrap(runnable)` or
`wrap(callable)`, which capture the current scope; or read the scope before the hop and bind it there
with `runIn(scope, …)`; or use `in(scope)`. Unbound, the work runs in the home scope; with a strict
supplier it fails.

Two consequences of the inheritance:

- A pool that grows during a bound call keeps that call's scope on the new thread, for the work of
  others too. Create pools at start-up, or hand them work through `wrap`.
- A long-lived service thread — a loop, a scheduler, a sweeper — that is started from a bound thread
  would keep that caller's scope. Start it with `Thread.Builder.inheritInheritableThreadLocals(false)`,
  as the runtime's own service threads are.

## Namespaces

A namespace is a folder on files (`<data dir>/<namespace>/`) and a column value in Postgres
([the data directory](./persistence/files.md#the-data-directory)).

| Kept per namespace | Kept for the installation |
|---|---|
| Stored agents, sessions with their messages, todo lists and LLM traces, stored skills, LLM configs and prices, the operator's tool settings, MCP server registrations, workflows, uploaded files, vector stores, user memory, extension content, the migration log | Users, their own tools, preferences and notifications, API tokens, connections and their credentials, the namespaces themselves, the task queue |

The stores need no record to work in a namespace: `NamespaceDemo` works in `acme` without creating
it. The record (`NamespaceDefinition`, in `runtime.namespaceService()`) says who may work there:

- `create(id, displayName, creator)` makes an empty namespace with the creator as its only admin.
  `ensure(id, displayName, admins)` creates it only if it is missing and never changes one that exists.
- An id matches `[a-z0-9][a-z0-9_-]{0,63}` and is none of the reserved ones (`NamespaceService.RESERVED`): `system`, `ns`, `api`, `admin`, `v1`,
  `task-queue`, `home`, `code-exec`, `tools`. Only creating is refused; a namespace stored under one still loads.
  `new Namespace(…)` itself only refuses a blank name.
- People are listed by e-mail in two lists, `admins` and `users` (`NamespaceRole.ADMIN`, `USER`).
  `invite`, `promote`, `demote`, `removeMember` and `leave` change them. Only the creator may `delete`.
- The **default namespace** is the setting `namespace`, `local` unless set; there is no namespace
  named `default`. It is open: every signed-in user is an admin there, until the setting
  `namespace-admins` names its admins. It cannot be deleted.
- Who may create a namespace is the access policy's: the installation's admins
  (`access.installation-admins`) and those in `access.namespace-creators`; `*` is every signed-in
  user. Blank, the default, is nobody else.

The checks of the access policy come from `AccessPlugin` (`mc-namespace-access`), which is optional;
the rules are on [Permissions](./permissions.md#the-default-rules). In Spring the settings carry the
prefix `mindconnect.`; the server's side is on
[Who may work where](./admin-ui/deploying.md#who-may-work-where).

## In Spring

- Without the namespace starter the runtime works in one namespace: the supplier is
  `ScopeSupplier.withHome(new Namespace(…))` of `mindconnect.namespace`. A thread nobody bound is the
  system of that namespace.
- `mc-agent-starter-namespace` declares a `StrictScope` bean, and the supplier is `ScopeSupplier.strict()`.
  Its `ScopeBindingFilter` binds each request to `Scope.of(namespace, user)`.
- The namespace of a request is the `/ns/{namespace}/` prefix, else the `X-Mindconnect-Namespace` header,
  else in the Admin UI the user's last choice, else the default namespace
  ([REST API](./rest-api.md)). A namespace the user is no member of answers `403`.
- Start-up work runs as the system of `mindconnect.namespace`. The start log says `namespace local`, or
  `namespace per call` when strict.

Own `ScopeSupplier` beans and the start message are on
[Spring Boot](./spring-starter.md#scope-own-beans-and-the-start).

## Who is the caller

| Where | The scope |
|---|---|
| Plain Java, `ManagementRuntimeBuilder` | `Scope.local()`: the system of `local`. `in(scope)` names another. A session of `SessionSpec.of(agent)` belongs to the user `local`. |
| Spring without the namespace starter | The system of `mindconnect.namespace`, on every thread. |
| Namespace starter, sign-in off | In the Admin UI and the agent server every request is the dev user, `mindconnect.auth.dev-user` (`mc_user`), who is also the installation's admin. In a host of your own a request without a sign-in is nobody in the default namespace. |
| Namespace starter, sign-in on | The signed-in user (`preferred_username`) in the namespace of the request ([Authentication](./authentication.md)). |
| An API token | The token's owner. The namespace the request names, else the default one ([Personal API tokens](./authentication.md#personal-api-tokens)). |
| A turn from the task queue | The scope that submitted it, the system mark included. |
| A workflow step | The namespace of the scope on the run's thread. Its tools and agents act for the caller the run carries, else for that scope's user, else for the user `workflow`. |
| A sub-agent | The namespace and user of the turn that called it ([Sub-agents](./sub-agents.md)). |

A tool does not ask the thread who called. It gets the caller as a `ToolCallScope`:
[Who the tool works for](./tools-per-user.md#who-the-tool-works-for-and-in-which-time-zone).
