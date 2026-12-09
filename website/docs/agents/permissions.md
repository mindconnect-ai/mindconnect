---
title: "Permissions: who may do what"
description: The access policy of an installation — principals, actions, resources, the default rules, groups, writing a rule of your own, replacing the policy, the audit listener, and how the Spring apps ask it.
---

# Permissions: who may do what

Demo: `AccessDemo` in `agents/demo/mc-agent-management-demo`.

Needs: [`mc-agent-management-bundle`](./dependencies.md#the-bundles); the API alone is
`mc-agent-access-api`, the default policy `mc-agent-access`.

One installation serves many users. Whether one of them may read, change or delete a session is a
single question, asked in one place: the installation's `AccessPolicy`. The runtime asks it wherever
a scope reaches a session — the `SessionManagement` a `ScopedManagement` hands out, `findSession`,
the `ManagedSessionHandle`s — and the Spring apps ask the same policy. It is a plugin's service like
any other: rules and groups are contributions, and a plugin of your own may replace the whole policy.

This is not the same as [approvals](./approvals.md), which decide which tool an agent may call.

## Principal, action, resource

```java
boolean allows(Principal who, AccessAction action, AccessResource what);
```

- **`Principal`** — who asks: a user, or nobody. A principal without a user is **the system** — a
  job, a migration, the command line in `Scope.local()` — and acts for the whole namespace. It holds
  the namespace the call works in and the groups the user is in there. The runtime makes it from the
  call's `Scope` with the `PrincipalResolver`, which asks every `GroupProvider`.
- **`AccessAction`** — five fixed verbs: `READ` (see it), `USE` (chat with an agent, have a tool
  called, search a store, load a skill), `WRITE` (submit, steer, cancel, resume, fork, rename, attach,
  switch the agent), `DELETE`, and `MANAGE` (create, change, delete and register agents, tools,
  stores, MCP servers, namespace settings).
- **`AccessResource`** — what the call acts on, typed, with its owner where it has one:
  `Session(id, owner)` (also `Session.ofOwner(user)`, the sessions of one user, and `Session.any()`,
  every user's), `Agent(name, owner)`, `Tool(name, group)`, `McpServer(name, transport)` with
  `PROCESS`, `DOCKER` or `REMOTE`, `VectorStore(name, scope, owner)`, `Skill(name)`, `Namespace(id)`.

What a refusal looks like depends on the action. A session the principal may not **read** does not
exist for it: it is missing from every list, `findSession` is empty, and a call that needs it says
"There is no session …" — never "access denied", which would tell that it is there. A session it
may read but not change or delete refuses with `AccessDeniedException`.

## The default rules

`AccessPlugin` installs them, and the management builder installs the plugin by default. A namespace
admin is a principal in the group `admin`, the installation's admins are in `installation-admin`.

| Who | Sessions | Agents, tools, skills, stores, remote MCP servers, the namespace | MCP servers that run on the host (`PROCESS`, `DOCKER`) |
|---|---|---|---|
| The system (no user) | everything | everything | everything |
| The owner | everything with their own sessions | — | — |
| A user of the namespace | nothing of another user's | `READ`, `USE`¹ | `READ`, `USE`¹ |
| A namespace admin (`admin`) | `READ`, `DELETE` on every session; `WRITE` only with `access.admin-writes-foreign-sessions` | everything¹ | `READ`, `USE`¹ |
| An installation admin (`installation-admin`) | as a namespace admin | everything¹ | everything¹ |

¹ Enforced from phase 2: today the runtime asks the policy about sessions only; the agents, tools,
stores, skills and MCP servers keep the checks they have. A store with an owner (a chat's upload
store) answers to its owner alone, admins included; one of a chat without an owner to its chat. A
user's own agent is theirs to shape.

Settings ([Settings a plugin declares](./plugins.md#settings-a-plugin-declares)):

| Setting | Default | What it decides |
|---|---|---|
| `access.admin-writes-foreign-sessions` | `false` | whether a namespace admin may also change another user's session — ask in it, steer, rename |
| `access.open-default-namespace-admins` | `false` | whether the users of the open default namespace, each an admin of its configuration, see each other's sessions; the Spring starter turns it on while sign-in is off |
| `access.installation-admins` | _(empty)_ | the installation's admins, by user id or e-mail address, comma-separated |

`AccessDemo` shows the rules at work — anna's session, ben who is a user like her, carol the admin,
and sam of the support team, whose rule follows below:

```java
// carol creates the namespace, and so is its admin; anna, ben and sam work in it as users.
runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
ScopedManagement anna = runtime.in(Scope.of(ACME, ANNA));
SessionId annasSession;
try (ManagedSessionHandle session = anna.openSession(SessionSpec.of(ASSISTANT))) {
    System.out.println("anna asks: " + session.ask("What is a thermos bottle for?"));
    annasSession = session.getSessionId();
}

// To ben, anna's session does not exist: not found, not listed.
ScopedManagement ben = runtime.in(Scope.of(ACME, BEN));
System.out.println("ben finds anna's session: " + ben.findSession(annasSession).isPresent());
System.out.println("ben lists " + ben.sessionManagement().getSessions().size() + " sessions");

// sam reads it through the support rule, and may not change it.
ScopedManagement sam = runtime.in(Scope.of(ACME, SAM));
System.out.println("sam reads " + sam.sessionManagement().getMessages(annasSession).size() + " messages");
try {
    sam.sessionManagement().rename(annasSession, "Read by support");
} catch (AccessDeniedException refused) {
    System.out.println("sam may not rename it: " + refused.getMessage());
}

// carol, the admin, reads it and deletes it, but may not ask in it.
ScopedManagement carol = runtime.in(Scope.of(ACME, CAROL));
try (ManagedSessionHandle session = carol.findSession(annasSession).orElseThrow()) {
    System.out.println("carol reads " + session.getMessages().size() + " messages");
    try {
        session.ask("Anything else?");
    } catch (AccessDeniedException refused) {
        System.out.println("carol may not ask in it: " + refused.getMessage());
    }
    session.delete();
}
System.out.println("anna finds her session after carol deleted it: " + anna.findSession(annasSession).isPresent());
```

## Groups

A `GroupProvider` answers `groupsOf(user, namespace)`; every one contributed is asked, and the
principal is in each group any of them names. The plugin contributes two: the namespace roles
(`admin` for a namespace's admins — in the open default namespace only with
`access.open-default-namespace-admins`, see [The open default namespace](./authentication.md#the-open-default-namespace))
and the installation's admins of `access.installation-admins`. Without a namespace service there are
no admins.

In the Spring apps the groups of the caller's token can join them: set
`mindconnect.access.token-groups-claim` to the claim that lists them — `groups` for Keycloak's group
mapper — and each group becomes `group:<name>` (`/support` becomes `group:support`). Off unless set.

## Writing a rule

An `AccessRule` votes `ALLOW`, `DENY` or `ABSTAIN`. The policy asks the rules in their order and the
first that does not abstain decides; where none decides, the answer is no. The default rules stand at
`Ordered.LAST`, so a rule contributed at the default order is asked before them. `AccessDemo`'s
support team brings its group and its rule in one plugin:

```java
static Plugin supportTeam() {
    return Plugin.of("support-team", registry -> {
        registry.contribute(GroupProvider.class,
                (user, namespace) -> user.equals(SAM) ? Set.of("support") : Set.of());
        registry.contribute(AccessRule.class, (who, action, what) ->
                who.inGroup("support") && action == AccessAction.READ && what instanceof AccessResource.Session
                        ? AccessVote.ALLOW : AccessVote.ABSTAIN);
    });
}
```

A rule before the default ones may also refuse what they would grant — here, deleting:

```java
PluginRegistry registry = registry(Plugin.of("read-only", into -> into.contribute(AccessRule.class,
        (who, action, what) -> action == AccessAction.DELETE ? AccessVote.DENY : AccessVote.ABSTAIN)));
```

A rule decides from what it is given: the principal's groups, the resource's owner. What it needs to
know about a user goes into a group, from a `GroupProvider`.

## Replacing the policy

The plugin offers its policy with `provideDefault`; a plugin that provides `AccessPolicy` replaces it,
rules and all. From `SessionAccessTest`:

```java
AccessPolicy nobodyButTheSystem = (who, action, what) -> who.isSystem();
try (ManagementRuntime runtime = runtime(Plugin.of("locked", registry ->
        registry.provide(AccessPolicy.class, () -> nobodyButTheSystem)))) {
```

`PrincipalResolver` is replaced the same way, for an installation whose groups come from elsewhere.

## The audit listener

Every decision of the default policy is told to each contributed `AccessDecisionListener`, after it
is made; a listener that fails changes no decision. `AccessDecision.reachesForeignResource()` says
whether a user was let at what belongs to another user — with the refusals, what an audit trail
keeps. The plugin's own listener logs a change, deletion or `MANAGE` of another user's resource at
`INFO`, and every refusal and every look at another user's resource at `DEBUG` (category
`ai.mindconnect.agent.access.service.AccessAuditLog`). A listener of your own:

```java
try (ManagementRuntime runtime = runtime(Plugin.of("audit", registry ->
        registry.contribute(AccessDecisionListener.class, decisions::add)))) {
```

## Spring

The REST API, the Admin UI and the chat page ask the runtime's policy for the caller of the request:
`SessionAccess` (and with it `CallerSessionAccess` and the vector stores of a chat), `Oversight` and
`SessionOwnership`. Reading a session (`ownedOrAdministered`) is `READ`, chatting in it (`owned`) is
`WRITE`, overseeing other users' data — usage, traces, working memory, memories — is `READ` on every
user's sessions. A request without a caller reaches nothing. The REST endpoints that change a session
still ask whether the caller may read it, as before.

The rules, groups and listeners of your application are plugins: a `Plugin` bean is installed into
the runtime ([Spring Boot](./spring-starter.md)), and the settings above are properties under
`mindconnect.`, such as `mindconnect.access.admin-writes-foreign-sessions=true`.
