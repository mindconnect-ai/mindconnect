---
title: "Permissions: who may do what"
description: The access policy of an installation — principals, actions, resources, the default rules, groups, where the runtime asks it (sessions, agents, tools, MCP servers, stores, skills, LLM configs, workflows), writing a rule of your own, replacing the policy, the audit listener, and how the Spring apps ask it.
---

# Permissions: who may do what

Demos: `AccessDemo` and `ToolAccessDemo` in `agents/demo/mc-agent-management-demo`.

Needs: [`mc-agent-management-bundle`](./dependencies.md#the-bundles); the API alone is
`mc-agent-access-api`, the default policy `mc-namespace-access`.

One installation serves many users. Whether one of them may read, change or delete a session, shape
an agent, have a tool called or search a store is a single question, asked in one place: the
installation's `AccessPolicy`. The runtime asks it wherever a scope reaches a session or an agent, a
model is offered tools, an MCP server is registered, a store or a skill is used — see
[Where the runtime asks](#where-the-runtime-asks) — and the Spring apps ask the same policy. It is a
plugin's service like any other: rules and groups are contributions, and a plugin of your own may
replace the whole policy.

Authorization is an optional plugin. `AccessPlugin` brings the policy and every check of a single
operation: it decorates the services listed under [Where the runtime asks](#where-the-runtime-asks), in
one list (`AccessCheck`). The management builder installs it by default; `.without(AccessPlugin.class)`
leaves it out. A host without it checks nothing: every user sees and changes every session, agent,
skill, store and configuration of the namespace. What is not access stays in the core either way — a
skill's name must be valid and unique, a session made for a scope's user belongs to that user, a
namespace's member and role changes ask its `NamespaceService`.

This is not the same as [approvals](./approvals.md), which decide which tool an agent may call.

## Principal, action, resource

```java
boolean allows(AccessPrincipal who, AccessAction action, AccessResource what);
```

- **`AccessPrincipal`** — who asks: a user, the system, or nobody. **The system** — a job, a migration,
  the command line in `Scope.local()` — is what its scope says it is, `Scope.system(namespace)`, and acts
  for the whole namespace; a principal without a user that is not the system is nobody, as an anonymous
  request, and is let do nothing. It holds
  the namespace the call works in and the groups the user is in there. The runtime makes it from the
  call's `Scope` with the `PrincipalResolver`, which asks every `GroupProvider`.
- **`AccessAction`** — five fixed verbs: `READ` (see it), `USE` (chat with an agent, have a tool
  called, search a store, load a skill), `WRITE` (submit, steer, cancel, resume, fork, rename, attach,
  switch the agent), `DELETE`, and `MANAGE` (create, change, delete and register agents, tools,
  stores, MCP servers, namespace settings).
- **`AccessResource`** — what the call acts on, typed, with its owner where it has one:
  `Session(id, owner)` (also `Session.ofOwner(user)`, the sessions of one user, and `Session.any()`,
  every user's), `Agent(name, owner)`, `Tool(name, group)`, `McpServer(name, transport)` with
  `PROCESS`, `DOCKER` or `REMOTE`, `VectorStore(name, scope, owner)`, `Skill(name)`, `LlmConfig(name)`,
  `McpExport(name)`, `Workflow(id)`, `Namespace(id)` (and `Namespace.toBeCreated()`, a namespace somebody wants to create).

What a refusal looks like depends on the action. A session or an agent the principal may not
**read** does not exist for it: it is missing from every list, a find is empty, and a call that needs
it says "There is no session …" — never "access denied", which would tell that it is there. What it
may read but not use, change or delete refuses with `AccessDeniedException`.

## The default rules

`AccessPlugin` installs them, and the management builder installs the plugin by default. A namespace's
admins are in two groups, one for each half of what an admin does:

- **`namespace-manager`** shapes the configuration: agents, tools, stores, skills, remote MCP
  servers, the namespace itself.
- **`namespace-overseer`** oversees the other users' data: reads and deletes their sessions, and
  changes them only with `access.admin-writes-foreign-sessions`.

The namespace role admin gives both. In the open default namespace every user is a manager, and an
overseer only with `access.open-default-namespace-overseers`. The installation's admins are in
`installation-admin`, which counts as both groups in every namespace, and they alone register an MCP
server that runs on the host.

Creating a namespace makes its creator its admin, so no namespace grants it: `MANAGE` on
`Namespace.toBeCreated()` is allowed to the installation's admins and to the `namespace-creator`s of
`access.namespace-creators` — `*` makes every signed-in user one. The Admin UI asks it for the **New
namespace** button and for the offer of a namespace of one's own
([Who may create a namespace](./admin-ui/deploying.md#who-may-create-a-namespace)).

| Who | Sessions | Agents, tools, skills, LLM configs, workflows, remote MCP servers, the namespace | Knowledge bases | MCP servers that run on the host (`PROCESS`, `DOCKER`) |
|---|---|---|---|---|
| The system | everything | everything | everything | everything |
| The owner | everything with their own sessions | — | — | — |
| A user of the namespace | nothing of another user's | `READ`, `USE` | `READ`, `USE`, `WRITE` | `READ`, `USE` |
| A manager (`namespace-manager`) | as a user | everything | everything | `READ`, `USE` |
| An overseer (`namespace-overseer`) | `READ`, `DELETE` on every session; `WRITE` only with `access.admin-writes-foreign-sessions` | as a user | as a user | as a user |
| An installation admin (`installation-admin`) | as an overseer | everything | everything | everything |

A store with an owner (a chat's upload store) answers to its owner alone, admins included; one of a
chat without an owner to its chat's user. A user's own agent is theirs to shape. Every user writes into a
knowledge base, as their agents' `vector_upsert` always did; creating and deleting one is the
managers'.

Settings ([Settings a plugin declares](./plugins.md#settings-a-plugin-declares)):

| Setting | Default | What it decides |
|---|---|---|
| `access.admin-writes-foreign-sessions` | `false` | whether an overseer may also change another user's session — ask in it, steer, rename |
| `access.open-default-namespace-overseers` | `false` | whether the users of the open default namespace, each a manager of its configuration, also oversee each other's sessions; the Spring starter turns it on while sign-in is off |
| `access.installation-admins` | _(empty)_ | the installation's admins, by user id or e-mail address, comma-separated; the Spring starter names the dev user while sign-in is off |
| `access.namespace-creators` | _(empty)_ | who may create namespaces besides the installation's admins, by user id or e-mail address, comma-separated; `*` for every signed-in user. `MC_NAMESPACE_CREATORS` in the Admin UI app |

`AccessDemo` shows the rules at work — anna's session, ben who is a user like her, carol the admin,
and sam of the support team, whose rule follows below:

```java
// carol creates the namespace, and so is its admin; anna, ben and sam work in it as users.
runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
ManagementRuntime anna = runtime.in(Scope.of(ACME, ANNA));
SessionId annasSession;
try (ManagedSessionHandle session = anna.openSession(SessionSpec.of(ASSISTANT))) {
    System.out.println("anna asks: " + session.ask("What is a thermos bottle for?"));
    annasSession = session.sessionId();
}

// To ben, anna's session does not exist: not found, not listed.
ManagementRuntime ben = runtime.in(Scope.of(ACME, BEN));
System.out.println("ben finds anna's session: " + ben.openExistingSession(annasSession).isPresent());
System.out.println("ben lists " + ben.sessionManagement().getSessions().size() + " sessions");

// sam reads it through the support rule, and may not change it.
ManagementRuntime sam = runtime.in(Scope.of(ACME, SAM));
System.out.println("sam reads " + sam.sessionManagement().getMessages(annasSession).size() + " messages");
try {
    sam.sessionManagement().rename(annasSession, "Read by support");
} catch (AccessDeniedException refused) {
    System.out.println("sam may not rename it: " + refused.getMessage());
}

// carol, the admin, reads it and deletes it, but may not ask in it.
ManagementRuntime carol = runtime.in(Scope.of(ACME, CAROL));
try (ManagedSessionHandle session = carol.openExistingSession(annasSession).orElseThrow()) {
    System.out.println("carol reads " + session.getMessages().size() + " messages");
    try {
        session.ask("Anything else?");
    } catch (AccessDeniedException refused) {
        System.out.println("carol may not ask in it: " + refused.getMessage());
    }
    session.delete();
}
System.out.println("anna finds her session after carol deleted it: " + anna.openExistingSession(annasSession).isPresent());
```

## Groups

A `GroupProvider` answers `groupsOf(user, namespace)`; every one contributed is asked, and the
principal is in each group any of them names. The plugin contributes three: the namespace roles
(`namespace-manager` and `namespace-overseer` for a namespace's admins — in the open default
namespace every user is a manager, and an overseer only with `access.open-default-namespace-overseers`,
see [The open default namespace](./authentication.md#the-open-default-namespace)) and the
installation's admins of `access.installation-admins`, and the `namespace-creator`s of
`access.namespace-creators`. Without a namespace service there are no
roles to have: every user is a manager, nobody an overseer.

In the Spring apps the groups of the caller's token can join them: set
`mindconnect.access.token-groups-claim` to the claim that lists them — `groups` for Keycloak's group
mapper — and each group becomes `group:<name>` (`/support` becomes `group:support`). Off unless set.
The server reads them from the token it verified when it binds the request's scope and puts them into the
scope, under the attribute `access.groups` (`TokenGroupAttribute`); the scope carries them into the work
the request starts, so a turn queued on a worker thread, where no request is, counts them as the request
did, and its tool calls and sub-agents with it: a turn keeps the token groups it was submitted with, however
late it runs. A namespace's own groups are read afresh at every check, so removing someone from one counts
at once, for the turns already queued too. Nothing a client sends — a header, a parameter — becomes that
attribute, and they count for the scope's user alone: asking for another user leaves them behind, so a turn an overseer starts in another user's session is decided for that user
with the groups the installation knows for them, not with the overseer's token groups.

## Groups and grants

A namespace's admins can say who may use which of its definitions — agents, tools, MCP servers, vector
stores, skills, LLM configs, workflows — without code. The namespace keeps its own groups, each a list of members by e-mail, and
its grants: a kind, a name (or a pattern such as `bank_*`), the grantees — `group:<name>` and `user:<email>` — and
the action, `USE`, which reading comes with. Both are stored with the namespace (`groups` and `grants` in
its record, on files and in Postgres alike); a record written before reads with none. From this version on, a
grant of a kind or action the server does not know — one a newer version saved, before rolling back — is
ignored there, logged once, and kept unchanged whenever the record is saved, so it is back in force after
rolling forward again.

- A definition no grant covers is open to every member of the namespace, as before.
- One a grant covers is for those the grant names, and the namespace's managers and the installation's
  admins. Everybody else may neither use nor read it: it is missing from their lists of agents, the model
  is not offered the tool, a call of it is refused, the store does not exist for them, a session does not
  load the skill.
- Managing a definition stays the managers'. There are no deny entries.

Two kinds act on a choice rather than on a list:

- **An LLM config's grant restricts a user choosing it as a model**: the chat's model picker lists only the
  configs the user may use (and the one the chat runs on), and switching a session to another model —
  in the chat's settings, through the Responses API's `model`, an ad-hoc agent definition — is refused
  with `AccessDeniedException`. It does not restrict a stored agent's own model: a definition's model is
  checked unless it is a stored agent's (`AgentSource.MANAGED`) and the stored agent of its name runs on
  that same model, so whoever may use an agent may use it on its model — an inline agent, a project's or
  the user's file under a stored agent's name is asked about its model like any other. Nor the system's calls — titles, summaries, response review, embeddings,
  voice, transcription, fallback models; the LLM gateways ask nothing. Testing a config — the Admin UI's
  **Test** button, `POST /api/llm-configs/{id}/test` — needs `USE` on it. The grant is on the name a user
  picks: an alias's own name, not its target — and resolving an alias to its config also needs `READ` on
  the target, so an alias shows no config the caller may not read.
- **A workflow's grant acts on its chat tool**: every stored workflow is the tool `workflow_<id>` in the
  tool group `workflow`, and the tool check also asks `USE` on `Workflow(id)`, so a grant on the workflow
  hides and refuses its tool; a grant on the tool's name still counts. Starting a workflow directly — a run
  or a resume from the Admin UI's Workflows screen or `/api/workflows` — needs `USE` on it as well, asked
  in `WorkflowAdminService` for both.

The plugin's group provider puts a user in `group:<name>` for each group of the namespace that lists their
address — the same form a token's groups take — and `GrantAccessRule` stands after the rules of other
plugins and before the default ones: on a definition with grants it allows those they name and refuses the
rest — also somebody it names only for another action —, managers and the system it leaves to the default
rules. It narrows no list: a list of any of these kinds is loaded whole, and
each one in it is checked, so a list, a lookup by name and a check of one always agree. The lists of
sessions stay filtered in the store.

The grants follow their definition: renaming an agent, a skill, an MCP server or an LLM config moves the
grants on its old name to the new one, and deleting one of those, a vector store or a workflow removes the
grants on its name — whether through the SDK, the REST API or the Admin UI. Grants on a pattern stay as
they are. An LLM config of the application's configuration cannot be renamed or deleted, and can still be
granted. A rename needs `MANAGE` under the stored name and under the new one, so that one who may manage
`mine-*` cannot take over `payroll` by saving it as `mine-x`, nor its grants with it. The services ask before
they write and tell the `AccessGrantFollower` (`mc-agent-access-api`, found in the registry) afterwards the
very resource they asked about — a chat's upload store with its owner, an MCP server with how it runs —, so
an owner deleting their own chat store takes its grants along. The follower decides nothing and refuses
nothing after the write: it trusts its callers, which have asked before they wrote. The definition and its
grants are kept in two stores, so the two writes are not one transaction.

From the SDK, `ManagementRuntime.accessManagement()` keeps them — `getGroups`, `setGroupMembers`,
`deleteGroup`, `getGrants`, `setGrants` and `clearGrants`, and the namespace's members with `getMembers`,
`setMember` and `deleteMember`; each call needs `MANAGE` on the namespace, and each change is audited. From
`GrantsDemo`, where carol restricts the agent `helpdesk` to the group `support`:

```java
// The group support with sam in it, and helpdesk for support only: stored with the namespace.
AccessManagement access = carol.accessManagement();
access.setGroupMembers("support", Set.of(samsEmail));
access.setGrants(AccessResource.Agent.of("helpdesk"), Set.of("group:support"), AccessAction.USE);
```

sam lists `helpdesk` and runs it; ben, a user like him, lists only `writer`, which has no grants, and
opening a session on `helpdesk` is refused. `clearGrants` opens a definition to every member again.

In the Admin UI a namespace's card has a **Groups** table for its admins — a group's members are entered
like an invitation. The agent, skill and LLM config forms have an **Access** field, *Everyone in the
namespace* or *Selected groups and people*; tools, MCP servers, vector stores, workflows and the LLM configs
of the application's configuration have an **Access** button that opens the same in a dialog — an MCP
server's grants go by its display name, which its tools are checked against, a workflow's by its id. The
REST API has the same under `/api/access`: `GET /groups`, `GET`, `PUT` and `DELETE /groups/{group}`, and `GET`,
`PUT` and `DELETE /grants/{kind}/{name}` with `kind` one of `agents`, `tools`, `mcp-servers`,
`vector-stores`, `skills`, `llm-configs`, `workflows`, and `GET /members` and `PUT /members/{email}` for the
namespace's members and their role — for the managers alone, 403 for anybody else. Its
errors answer with the API's JSON error body, as the rest of the REST API does. The REST API and the
Admin UI both go through `AccessApiService` (`mc-agent-api-service`).

Every change to a group or a grant is told to the `AccessAuditListener`s as an `AccessChange` — who,
on what, and what changed; the plugin's audit log writes it at `INFO`.

## Where the runtime asks

With the access plugin the registry hands out only checked services: the `AgentManagement` and
`SessionManagement` of a `ManagementRuntime`, the agent a session resolves, the `SkillRepository`, the
`VectorStoreService`, the `LlmConfigRepository` and `LlmPriceRepository` (and the LLM services over them)
the `WorkflowDataRepository` and the `WorkflowInstanceRepository` (a workflow's runs) ask the policy for each object, for the user of the scope at hand —
whoever obtains them, the SDK, the REST API, the Admin UI or a tool. Each write of a definition is
checked and told to the audit in one step: created, changed, renamed, deleted. A test of the builder
fails when a store that should be checked is handed out unchecked. The LLM configs and workflows a host
hands its doors — made with `ReadCheckedLlmConfigService.of(registry)` and
`ReadCheckedWorkflowRepository.of(registry)`, no longer Spring beans — answer, besides, only
what the caller may `READ`; the runtime
reads the registry's own, so a running session's model, a workflow tool and an ingestion are not filtered.
What the principal may not `READ` does not exist for it: missing from every list, a find empty, a call
that needs it "not found". The `SessionRepository` itself is the store below the management and is handed out as it is; a host
reaches sessions through `runtime.sessionManagement()`.

| Where | Asks | What a refusal looks like |
|---|---|---|
| The `SessionManagement`, `openExistingSession` and the handles of a `ManagementRuntime` | `READ` to see a session, `WRITE` to ask, steer, cancel, resume, fork, rename, attach, switch the agent, open a session under it, `DELETE` to delete | not found; `AccessDeniedException` |
| The `LlmCallTraceRepository` a host gets with `runtime.get(...)`, the Admin UI's traces | `READ` on the session to see its model calls — a call by its id or turn is left out where it may not —, `DELETE` on it to delete them; writing a call passes | not found; `AccessDeniedException` |
| The `AgentManagement` of a `ManagementRuntime` | `READ` to see an agent — to change or delete it too —, `MANAGE` to create, change, copy, delete it, a rename under both names | not found; `AccessDeniedException` |
| Opening a session on an agent, switching a session to one, a sub-agent's session | `USE` on the agent, for the session's user — and on the stored agent the session or its definition names by id, whose memory, stores and tools it reaches; `USE` on its model unless the definition is a stored agent's on that agent's own model | a stored agent one may not `READ`: not found; `AccessDeniedException` |
| The skills, LLM configs and workflows as the REST API and the Admin UI see them | `READ` to list, find or resolve one — to change or delete it too —, `MANAGE` to save or delete it, a rename under both names | not there: not listed, not found (`NotFoundException` on a write); `AccessDeniedException` |
| Testing an LLM config, running or resuming a stored workflow | `USE` on it | `AccessDeniedException` |
| A stored workflow's runs, the `WorkflowInstanceRepository` and the `WorkflowRunner` a host gets with `runtime.get(...)` — the REST API's and the Admin UI's too | seeing one: `READ` on its workflow, and the run being the caller's own or the caller overseeing the namespace (`READ` on every user's sessions); deleting one it sees: its own, or `MANAGE` on the workflow; starting a run and resuming one it sees: `USE` on the workflow. A run started for nobody the overseers and the workflow's managers see and delete; a run kept before runs named their stored workflow, known only by the workflow's name, only the overseers see, delete and resume. In the Admin UI a run is there only under its own workflow's address. Deleting a workflow deletes the runs that name it; the system's work sees them all | not there: not listed, 404; `AccessDeniedException` |
| A workflow step that defines its agent inline | what opening a session asks: `USE` on the agent's name and on its model; nothing is stored, so no `MANAGE` | the step fails with `AccessDeniedException` |
| The tools offered to the model (`SessionHook.TOOL_OFFER`), each call (`ToolHook.CALL`) | `USE` on the tool, by its name and group; a tool of an MCP server also `USE` on the server, `workflow_<id>` also `USE` on the workflow | the tool is not offered; a call is answered in the tool's place |
| The chat's model picker | `USE` on each LLM config | the config is not listed |
| The MCP servers as the Admin UI lists and opens them | `READ` on the server, with how it runs; the gateway resolving the servers for a running agent asks nothing here — each tool is asked for `USE` | not listed, not opened |
| Registering, changing, probing, deleting an MCP server | `MANAGE` on the server, with how it runs, a rename under both names; `READ` on a stored one to change, refresh — which asks the server again right away — or delete it | a stored server one may not `READ`: not found (`NotFoundException`), a delete does nothing; `AccessDeniedException` |
| The `VectorStoreService` | `READ` to list or find a store, `USE` to search it, `WRITE` to add or remove entries, `MANAGE` to create or delete a store; `MANAGE` on the namespace to purge it | not found (`NotFoundException`); `AccessDeniedException` |
| The skills of a session | `USE` on the skill, for the session's user; the stored skills are read as the system | the skill is not there |

The tools, the stores and the skills are asked for the session's user, in the namespace the session
runs in: a session acts for its user, and so does each sub-agent's session — what its agent names and
its user may, both. A session without a user is the system's and keeps every tool and skill. A module
below the management finds the policy as `AccessGuard` in the registry, which asks it for the work at
hand and only asks; where there is none, nothing is checked. A name another agent has is refused with
"There is an agent named X already", even where the caller may not read that agent; only one who may manage
that name gets that far, since a create or a rename needs `MANAGE` on it first.

A store's owner — a chat's upload store is its user's — answers for it; one without an owner, written
before stores had one, answers to its chat's user. A chat's own store is registered for its user; any
other store is the managers' to create. Templates and indexes every user of the namespace reads; saving
or deleting one needs `MANAGE` on the namespace (`Namespace(id)`).

A store's ingestion workflow is its template's choice, and only the namespace's managers write
templates: an upload needs `WRITE` on the store and no right on the workflow, which is loaded as the
system. Its tool steps still run for the chat's user.

What the runtime does for the whole namespace runs as the system: `ScopeSupplier.runAsSystem(…)` and
`callAsSystem(…)` run a body as the system of the current scope's namespace, `runIn(Scope.system(namespace), …)` in a
namespace of your choice (`Scope.of(namespace)` is nobody, and is let do nothing) — deleting a chat's store with its chat, for one. Code beside a checked service
that must see beyond the caller runs the same way.

Deleting a namespace is its creator's alone, checked once by the `NamespaceService`; the purges that
follow — sessions, workflows and their runs, vector stores — run as the system and ask nothing per item.

`ToolAccessDemo` lets the group `trading` alone use the `bank_*` tools. The rule:

```java
static Plugin tradingDesk() {
    return Plugin.of("trading-desk", registry -> {
        registry.contribute(GroupProvider.class,
                (user, namespace) -> user.equals(ADA) ? Set.of("trading") : Set.of());
        registry.contribute(AccessRule.class, AccessRule.on(AccessResource.Tool.class, (who, action, tool) ->
                action == AccessAction.USE && tool.name().startsWith("bank_")
                        ? (who.inGroup("trading") ? AccessVote.ALLOW : AccessVote.DENY)
                        : AccessVote.ABSTAIN));
    });
}
```

The teller names `bank_balance`, `bank_transfer` and `weather`. In ada's session the model is offered
all three, in bob's `weather` alone; when bob's model calls `bank_transfer` all the same, the call is
answered with `Error: bank_transfer is not permitted for this user` and the bank runs nothing.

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
        registry.contribute(AccessRule.class, new SupportReadsSessions());
    });
}
```

The rule votes, and it also says which sessions it lets support read, so that lists stay in the store's
query — see [Lists are filtered in the store](#lists-are-filtered-in-the-store):

```java
record SupportReadsSessions() implements AccessRule {

    @Override
    public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
        return who.inGroup("support") && action == AccessAction.READ && what instanceof AccessResource.Session
                ? AccessVote.ALLOW : AccessVote.ABSTAIN;
    }

    @Override
    public Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        return Optional.of(who.inGroup("support") && action == AccessAction.READ
                && type == AccessResource.Session.class ? AccessFilter.all() : AccessFilter.none());
    }
}
```

A rule before the default ones may also refuse what they would grant — here, deleting:

```java
PluginRegistry registry = registry(Plugin.of("read-only", into -> into.contribute(AccessRule.class,
        (who, action, what) -> action == AccessAction.DELETE ? AccessVote.DENY : AccessVote.ABSTAIN)));
```

A rule decides from what it is given: the principal's groups, the resource's owner. What it needs to
know about a user goes into a group, from a `GroupProvider`.

## Lists are filtered in the store

A list does not load the namespace to check each session or agent: the store asks for the ones the scope
may read in its own query — on Postgres a condition such as `user_id = ANY(?)`, on files a test of each
one as it is read. The session stores filter `findAll`, `findByUser` and `findByParent`, the agent stores
`findAll`; reading one by its id is not filtered there, the management checks it.

The filter is the policy's answer to `filterFor(principal, action, type)`, an `AccessFilter`: `all()`,
`none()`, `ownedBy(users)`, `keys(ids or names)` or `anyOf(filters)`. The default policy gathers what each
rule `narrow`s to — by the default rules a user lists their own sessions, an overseer and the system every
one, everybody every agent. A rule counts only for the kinds it `concerns()` — by default every kind;
`AccessRule.on(AccessResource.Tool.class, …)` makes one about tools alone, as `ToolAccessDemo`'s is, and
the lists of sessions and agents stay filtered. A rule that concerns the kind and does not narrow, as a
lambda does not, makes the list every one, marked imprecise: it costs speed, never access, since the check
of each one behind the list stays. A
refusal is not taken off the filter either, for the same reason — the grants' rule refuses, and the check
of each one leaves out what is granted to others. A rule that only ever abstains or refuses for some
principal says `AccessFilter.none()` for them.

A store gets the filter from the `AccessFilterSupplier` in the registry, for the scope at hand, as it gets
the namespace from the `ScopeSupplier`; without the access plugin it lists every one. A store on Postgres
turns it into SQL with `AccessFilterSql.of(filter, ownerColumn, keyColumn)` (`mc-access-sql`), which
answers with an `mc-jdbc` `SqlCondition`: its `sql()` goes into the query, its `parametersAfter(...)` to
`Sql`.

What the runtime does for the whole namespace runs as the system and sees every session, whichever user's
call set it off: the migrations and the seeding of a namespace's first use, the children of a deleted
session, a caller's sub-agent sessions, the usage of a session with those under it, the turns under a
session that is stopped. Code of your own that must see beyond the user runs with the `ScopeSupplier`'s
`runAsSystem` or `callAsSystem`, binds `Scope.system(namespace)` around it with `runIn`, or lists through
`SystemSessionRepository.of(…)`.

## Replacing the policy

The plugin offers its policy with `provideDefault`; a plugin that provides `AccessPolicy` replaces it,
rules and all. From `SessionAccessTest`:

```java
AccessPolicy nobodyButTheSystem = (who, action, what) -> who.isSystem();
try (LocalManagementRuntime runtime = runtime(Plugin.of("locked", registry ->
        registry.provide(AccessPolicy.class, () -> nobodyButTheSystem)))) {
```

`PrincipalResolver` is replaced the same way, for an installation whose groups come from elsewhere.

## The audit listener

Every decision of the default policy is told to each contributed `AccessAuditListener`, after it
is made; a listener that fails changes no decision. `AccessDecision.reachesForeignResource()` says
whether a user was let at what belongs to another user — with the refusals, what an audit trail
keeps. A change to a namespace's groups or grants comes to `onChanged(AccessChange)`; a decision to `onDecided(AccessDecision)`. The plugin's own listener logs a change, deletion or `MANAGE` of another user's resource at
`INFO`, and every refusal and every look at another user's resource at `DEBUG` (category
`ai.mindconnect.namespace.access.service.AccessAuditLog`). A listener of your own:

```java
try (LocalManagementRuntime runtime = runtime(Plugin.of("audit", registry ->
        registry.contribute(AccessAuditListener.class, decisions::add)))) {
```

## Spring

The REST API, the Admin UI and the chat page ask the runtime's policy for the caller of the request:
through the checked services and `runtime.accessGuard()` (in the Admin UI `CallerSessionAccess`, in the
chat page `SessionOwnership`); the vector stores they reach through the checked `VectorStoreService` alone. Inspecting a session (`openForInspecting`) is `READ`,
chatting in it (`openForWriting`) is `WRITE`, seeing other users' data — usage, traces, working memory, memories — is `READ` on every
user's sessions. A request without a caller reaches nothing.

The REST endpoints that change a session — chat, steer, cancel, answer a question, withdraw a waiting
message, fork as child, compress, change the working directory, attach and detach files, delete
messages — ask for `WRITE`, deleting it for `DELETE`: a session the caller may not read answers 404,
one they may read but not change 403. The vector store endpoints ask nothing themselves: the service's
not found answers 404, its `AccessDeniedException` 403 — a store granted to somebody else is not in the
caller's list, and its detail and entries are 404. So do the skills, LLM configs and workflows: one the
caller may not read is not listed, and reading, changing, deleting, testing or running it answers 404, as
does a workflow run the caller may not see and changing an MCP server the caller may not read; a
`NotFoundException` that reaches the REST API is a 404 `not_found` (`ApiErrorAdvice`). In the Admin UI every
write of a definition asks the policy for `MANAGE` through the same checked services — the app wraps
nothing a second time; changing or deleting an agent the caller may not read answers 404 there and in the
REST API alike; only the routes (`NamespaceAccessInterceptor`) still ask the role.

The rules, groups and listeners of your application are plugins: a `Plugin` bean is installed into
the runtime ([Spring Boot](./spring-starter.md)), and the settings above are properties under
`mindconnect.`, such as `mindconnect.access.admin-writes-foreign-sessions=true`.
