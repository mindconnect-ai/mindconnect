---
title: Many users and namespaces
description: One installation for several users and namespaces without Spring — ManagementRuntimeBuilder, scopes, stored agents, stored agents as sub-agents, and what a session keeps of its agent.
---

# Many users and namespaces

Demos: `NamespaceDemo`, `StoredAgentDemo` and `ManagedSubAgentDemo` in
`agents/demo/mc-agent-management-demo`.

Needs: [`mc-agent-management-bundle`](./dependencies.md#the-bundles).

## Namespaces and scopes

`NamespaceDemo` stores an agent of the same name in two namespaces, with different instructions, and
asks each on anna's behalf. The agents are stored by each namespace's system (`Scope.system(namespace)`):
in a namespace that is not the open default one, a user creates agents only as its manager. A session
opened in a scope stays in its namespace, for its user (`acme` and `globex` are `Namespace`s, `anna` a
`UserId`):

```java
try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .dataDirectory(Files.createTempDirectory("namespace-demo"))
        .build()) {
    // The same name in both namespaces, with different instructions; stored by each namespace's system,
    // as an installation sets up its namespaces: anna uses the agents, she does not manage them.
    runtime.in(Scope.system(acme)).agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Answers for Acme.")
            .withInstructions("You work for Acme, which makes rocket skates. One sentence.")));
    runtime.in(Scope.system(globex)).agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "gpt-6-luna")
            .withDescription("Answers for Globex.")
            .withInstructions("You work for Globex, which makes doomsday devices. One sentence.")));

    for (Namespace namespace : List.of(acme, globex)) {
        // Opened in the namespace for anna, the handle stays there.
        AgentId assistant = runtime.in(Scope.system(namespace)).agentManagement().findAgentByName("assistant").orElseThrow().id();
        try (ManagedSessionHandle session = runtime.in(Scope.of(namespace, anna)).openSession(assistant)) {
            System.out.println(namespace.value() + ": " + session.ask("Who do you work for, and what do you make?"));
        }
    }
    for (Namespace namespace : List.of(acme, globex, Namespace.DEFAULT)) {
        int numberOfSessions = runtime.in(Scope.of(namespace, anna)).sessionManagement().getSessions(anna).size();
        System.out.println("anna's sessions in " + namespace.value() + ": " + numberOfSessions);
    }
}
```

One runtime serves many namespaces. Sessions, agents, skills and the operator's tool settings are
kept per namespace: `runtime.in(Scope.of(namespace, user))` is the runtime seen from that scope, and
everything got or done through it works there, on any thread. The handles it opens are the runtime's
and close with it. A program with one namespace acts for a user with
`runtime.in(Scope.of(Namespace.DEFAULT, user))`; where nothing is bound, the runtime itself acts as
`Scope.local()`, the system of the namespace `local`, or as the home scope the program gave the builder. `scopeSupplier().runIn(scope, body)` binds a scope to the
calling thread for a body that needs it bound — the session runtime underneath, say. Users, their own
tools and the namespaces are kept for the whole installation, under `<data>/system`.

`ManagementRuntimeBuilder` (`mc-agent-management-builder`) is that installation on files, ready
made: sessions, stored agents, stored skills, users, namespaces and each user's own tools under one
data directory, `ManagementPlugin` over them, the tool registry with the tools of the class path and
the built-in tools working in each session's working directory. It builds a
`LocalManagementRuntime`, a `ManagementRuntime` (`mc-agent-management-api`) that stands on its own.
`ManagementRuntime` is the one interface for every client: `agentManagement()`, `sessionManagement()`,
`turnService()`, `accessManagement()`, `sessionWorkspaceManagement()` (a session's working memory and own
directory by session id, as the handle's methods of the same name), `ownToolService()` (the caller's own tools), the
installation-wide `userService()`, `userToolService()` (any user's own tools, by user id) and
`namespaceService()`, `openSession(spec)`, `openSession(agentId)`,
`openExistingSession(sessionId)`, `listen(sessionListener)`, `get(type)`, `scope()` (who it acts for) and `close()`. Every service
acts for the caller the runtime knows — in the process the scope bound to the calling thread — and
checks itself what that caller may do. The local runtime adds `scopeSupplier()`, which binds a scope
for the special cases, and `in(scope)`, the runtime acting for one namespace and user on any thread,
the way to everything kept per namespace. A user's sessions are listed with
`sessionManagement().getSessions(user)`; `sessionManagement().listen(user, listener)` tells what
changes about a user's sessions, in every namespace ([Listening](./streaming.md#listening)); `listen(sessionListener)`
hears every session of the caller's user in its namespace — what changes about them and
every turn's events, pieces, waits and end — the ones opened after it included, until the
subscription or the runtime is closed.

Code without a request of its own — a library, a job, a demo — names its scope with `in(scope)`.
Code whose thread already carries the scope — a web request the server's filter bound — uses the
runtime itself: its services read the thread's scope, and what it opens, finds or listens to is in the
scope the thread carries at that call; a handle it hands out keeps acting for that caller. Who needs
the acting scope asks `runtime.scope()`: the thread's on the local runtime, the fixed one on an `in(scope)` view. A host that works on sessions and turns as such gets
`SessionService` and `TurnService` with `runtime.get(...)`; they work in the calling thread's scope.

`openSession(spec)` opens the session through the session management, as `sessionManagement().createSession(spec)`
does — the directory policy, the default working directory and type, and the mark of a stored agent
apply — and hands out a `ManagedSessionHandle`: a `SessionHandle` that acts for the caller it was
opened by, on any thread — `ask`, `run`, `submit`, `getMessages`, `listen`,
and what the management does to a session: `fork()` (a handle on the copy), `rename(title)`,
`useAgent(agentId)`, `attachFile(attachment)`, `detachFile(fileName)`, `changeDirectories(directories)`,
`findOwnDirectory()` (the directory the session always keeps), `getWorkingMemory()`, `compress()`, `delete()`. Each is one call on a service of the
runtime, which refuses what the caller may not do (`AccessDeniedException`); whoever holds the handle
binds no scope.
`openSession(agentId)` opens the scope user's session on the stored agent, as `useAgent` switches a session to it; a name is looked up with `findAgentByName`.
`openExistingSession(sessionId)` is the handle on a session of the namespace that exists; a scope with a user
sees only that user's sessions — another user's is not found, as one that does not exist (a `find…` answers empty; a `get…`, an update
or a delete throws `ai.mindconnect.common.NotFoundException`, in the REST API `404 not_found`) — and a
scope without a user, as an admin or a job acts, every session of the namespace. Closing a
handle ends the listeners put through it; closing the runtime ends all listeners.

A session on a stored agent is opened through the management, with the same `SessionSpec` the
session runtime takes, made from the stored agent (`ManagedAgent`):
`sessionManagement().createSession(agent.sessionSpec(user).inDirectory(project))`; one on a
definition of its own is `sessionManagement().createSession(SessionSpec.of(user, definition))`. There is no
spec without an agent. The spec
also says `childOf(parent)`, `withDirectories(…)` and `withMetadata(ManagedSession.TYPE,
…)`; each directory passes the installation's `SessionDirectoryPolicy`. A turn in such a session is
started like any other, with the `TurnService`, and
runs on the definition the session keeps.

## Stored agents

`StoredAgentDemo` stores an agent, opens a session on it, edits the stored agent and asks again. The
session goes on with the agent as it began; a fork taken up on the edited agent keeps the history:

```java
ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, UserId.of("ada")));
ManagedAgent agent = ada.agentManagement().create(ManagedAgent.of(AgentDefinition.of("explainer", "gpt-6-luna")
        .withDescription("Explains household things.")
        .withInstructions("Answer in one short sentence, in English.")));
ManagedSessionHandle session = ada.openSession(agent.id());

System.out.println("1. " + session.ask(question));

ada.agentManagement().update(agent.id(), agent.version(), stored ->
        stored.withDefinition(stored.definition()
                .withInstructions("Answer in one short sentence, in German.")));

System.out.println("2. same session: " + session.ask(question));
System.out.println("   its agent: " + ada.sessionManagement().getSession(session.sessionId())
        .agent().orElseThrow().outdated().map(Enum::name).orElse("current"));
ManagedSessionHandle fork = session.fork();
fork.useAgent(agent.id());
System.out.println("3. new session with the history: " + fork.ask(question));
```

A session keeps the stored agent's definition as it was when the session began; what is changed in
the session — `changeAgent(sessionId, definition)` — changes the session's copy, never the stored
agent. `sessionManagement().getSession(sessionId).agent()` is a `SessionAgent`: the copy,
`changedInSession()` (the copy differs from what the session began with) and `outdated()` —
`AGENT_CHANGED` once the stored agent was edited since, `AGENT_DELETED` once it is gone, empty
otherwise. Continuing the history on the agent as it is now is a fork taken up on it:
`useAgent(fork(sessionId).id(), agentId)`. What is resolved by name at each turn is not part of the
copy and stays live: whether a tool exists and is switched on, the permission rules, the LLM config
behind the model's name, the skills' content and the MCP servers. A session stored by an earlier
version that followed its agent takes the agent as it is at its next turn or when it is read, from
then on as any other.

## Stored agents as each other's sub-agents

`ManagedSubAgentDemo` stores a researcher and a lead that names it as its sub-agent; the lead hands
every question about the company to the researcher, in the background when the question comes with
others:

```java
ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, UserId.of("ada")));
ada.agentManagement().create(ManagedAgent.of(AgentDefinition.of("researcher", "gpt-6-luna")
        .withDescription("Looks things up in the archive of the company Nordlicht.")
        .withInstructions("Search the archive with a few keywords, then answer in one sentence from what it returns.")
        .withTools("archive_search")));
ada.agentManagement().create(ManagedAgent.of(AgentDefinition.of("lead", "gpt-6-luna")
        .withDescription("Answers questions about the company Nordlicht.")
        .withInstructions("You have no archive: hand every question about Nordlicht to the researcher with run_agent, "
                + "without a session name. A Nordlicht question on its own: wait for the answer. A Nordlicht "
                + "question that comes with other questions: start the researcher with background: true, "
                + "answer the other questions at once, and pass the researcher's answer on when it arrives. "
                + "Answer in one sentence.")
        .withSubAgents("researcher")));
```

A sub-agent works in a session of its own under the caller's, in the same namespace and for the same
user; how sub-agents work is on [Sub-agents](./sub-agents.md).

## What the builder takes

A host with more to install says so: `registry(registry)` hands in a registry of its own, and what it
installed into it first comes before the installation's plugins; `scope(scopeSupplier)` replaces the calling thread's scope
(`ScopeSupplier.strict()`, or `ScopeSupplier.withHome(…)` for one namespace); `setting(PersistenceSetting.of(...))` keeps the stores in memory or in Postgres
instead of on files ([Persistence](./persistence/index.md)); the task queue is in memory unless
`setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, …)` says `file` or `postgres`; `without(type)` leaves one of the
installation's plugins out for a host that installs it itself; `preferPlugin(name, implementation)` chooses
among plugins of one name ([alternatives](./plugins.md#alternatives-one-name-several-implementations)); `userHomes()` is a server's directories — a home per
user below the data directory, sessions within it, the instruction files, skill files and a
project's agents read where the settings say — with the registry's tools alone.

Beside these it takes the session builder's `model(…)`, `chatGateway(…)`, `defaultModel(…)`,
`modelGateway(…)`, `agent(…)`, `skill(…)`, `permissionRule(…)`, `permissionMode(…)`,
`approvalMemory(…)`, `inputGuard(…)`, `outputGuard(…)`, `promptRenderer(…)`, `promptVariable(…)` and
`setting(…)`, with the same meaning. It leaves out what an installation does another way: the tools are
the registry's (`tool(…)`, below), so there is no `toolResolver(…)`, `tools(…)` or
`mcpServer(…)`; and skills or agents from elsewhere than `skillDirectory(…)` and `agentDirectory(…)` come from a
`plugin(…)` that contributes a `SessionSkillResolver` or `SessionAgentResolver`, not from
`skillResolver(…)` or `agentResolver(…)`.

`tool(Tool…)` puts a tool of the program's own into the tool registry, without `META-INF/services`: as with the session builder's `tool(…)`, an agent that names it is offered it, and beyond that a user can switch it on in `ownToolService()` (or `userToolService()` on the runtime) and the operator's tool settings and permission rules apply; a name a tool of the class path has already fails `build()`. An agent naming a registry tool is what offers it; whether a call runs, asks or is refused is decided as for any other tool ([which calls ask](./approvals.md#which-calls-ask)) — the registry states no permission rule of its own, so `permissionRule(…)`, the settings files and `permissionMode(…)` (in the Spring starter `mindconnect.agent.tools.permission-mode`) hold for a registry tool as for any other.

A tool a user switches on must be in the tool registry: a `ToolProvider` on
the class path (`META-INF/services`), or an MCP server's. `UserToolDemo` and `NamespaceDemo` in
`agents/demo/mc-agent-management-demo` show both halves. The files around a
session are read only where the program says so: `instructionFiles(userDirectory)` (`AGENTS.md`),
`skillDirectory(userDirectory)` (the user's and the project's `.mindconnect/skills`), `projectAgents()`
(`.mindconnect/agents`), `agentDirectory(directory)` (the user's agents, same format; a project's agent
of the same name wins), `settingsFiles(userDirectory)` (permission rules and model settings, below).
`home(Path)` does all five and `dataDirectory(home/data)` at once, laid out as
`DirectorySessionRuntimeBuilder` lays out its home (`SettingsFilePlugin.DEFAULT_HOME`, `~/.mindconnect`).

The directory adapters these switches turn on live on the session level, in
`mc-agent-session-directory`: `DirectoryPromptPlugin`, `SkillFilePlugin`, `ProjectAgentPlugin`,
`UserAgentPlugin`, `SettingsFilePlugin`. `SkillSourcePlugin` (management) puts the stored skills
below the files: project over user over stored.

## Who may work where

Which user may read, change or delete which session — their own, an admin's oversight, a rule of your
own — is the installation's access policy: [Permissions: who may do what](./permissions.md).

On a server, who may work in which namespace — admins and users by e-mail address, a namespace per
brand, a namespace of one's own — is configured for the application:
[Deploying the Admin UI](./admin-ui/deploying.md#who-may-work-where). In Spring Boot the same runtime is
a bean ([Spring Boot](./spring-starter.md)); a server with a REST API is the [REST API](./rest-api.md).
