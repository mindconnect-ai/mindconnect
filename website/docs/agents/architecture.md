---
title: Architecture
description: How the runtime is built — a container that hands out services, the builder and what it takes, the default plugins, and what an installation adds.
---

# Architecture

This page explains how the runtime is put together. How to *use* each part is on the guides
([Quickstart](./quickstart.md), [Tour of the use cases](./tour.md)); what each level can do is on
[Capabilities by level](./capabilities.md).

`mc-agent-session-builder` assembles a `SessionRuntime` without Spring: one
dependency and one builder, `SessionRuntimeBuilder`, that put the engine and the
default capabilities together in the process, with agents, tools and skills
handed over in code. What `build()` returns is the runtime API's port
`SessionRuntime` (`mc-agent-session-api`), a container. What a program works with is
what it hands out: `openSession(spec)` opens a session and hands out a `SessionHandle`, which
asks, runs, streams, answers, steers and cancels the session's turns without naming it each time;
`openExistingSession(sessionId)` is the handle on a session that exists. For a host that serves many
sessions by id it hands out two services: the `SessionService`, which opens, finds and reads
sessions, and the `TurnService`, which runs, answers, steers and cancels turns. Closing the runtime
closes its handles and services. Application code is given the handle or the service it needs, not
the runtime ([containers and services](#containers-and-services)).
A program takes the builder, with the model,
the built-in tools and the stores on files, as `mc-agent-bundle`; one installation
for several users as `mc-agent-management-bundle` (see
[Dependencies & bundles](./dependencies.md)).
## Containers and services

A runtime is a container; the API is what it hands out. What `build()` returns is what
a program holds and closes; the work is done on the handles and services it hands out:

| Container | Hands out |
|---|---|
| `AgentLoop` | nothing: the loop is its own API (`run`, `resume`, `ask`, `cancel`) |
| `SessionRuntime` | `openSession(spec)` and `openExistingSession(sessionId)` — a `SessionHandle` on one session: ask, run, stream, answer, steer, cancel, listen, fork, and a `TurnHandle` on each of its turns (`submit`, `findTurn`, `findUnfinishedTurn`) to read, wait for, listen to, steer or cancel it — and, by session id for hosts, `sessionService()` — open a session, find one, read what was said in it, hear what happens in it — and `turnService()` — run a turn, answer what it asks, say something into it, cancel it |
| `ManagementRuntime` | the one interface for every client: `agentManagement()`, `sessionManagement()`, `turnService()`, `ownToolService()`, `openSession(…)` and `openExistingSession(…)` (a `ManagedSessionHandle`), `listen(…)` and the installation-wide `userService()`, `userToolService()` and `namespaceService()`, each acting for the calling thread's scope, and `scope()`, who that is; in the process `LocalManagementRuntime` adds `in(scope)`, the same acting for one namespace and user on any thread, and `scopeSupplier()` |

A program that holds a session takes its handle; a host that serves many sessions by id takes the
service it needs — a class that asks questions takes the `TurnService` — and keeps the runtime where
it is built and closed. A method named `get…` yields what it
names — a list, which may be empty, or the thing itself, else an exception —
and what `find…` looks for may be absent: it answers an `Optional`.

The short way through a turn that may ask for something, on every level with
sessions, is the `SessionHandle` of `openSession(spec)`, or of `openExistingSession(sessionId)` for a session
that exists — on the management level those of `runtime.in(scope)`, which hand out a
`ManagedSessionHandle`:

```java
try (SessionHandle session = runtime.openSession(SessionSpec.of(agent))) {
    Turn turn = session.run(SessionTurnRequest.text("Restart billing."));
    if (turn.waitsForAnswer()) {
        Interruption asked = turn.interruptions().getFirst();       // what it asks: an approval, a question
        turn = session.resume(List.of(InterruptionAnswer.approve(asked.id())));
    }
    System.out.println(turn.text());
}
```

`run` and `resume` wait until the turn stands still; `submit` and
`submitResume` are the same without waiting. The handle also finds a turn of its session by id
(`findTurn`) and lists the sessions of its sub-agents (`getSubAgentSessions`); the `TurnService`
(`findTurn`) and the `SessionService` (`getSubAgentSessions`) do the same for any session by id
([Steering and follow-ups](./steering.md#by-session-id)).

## Values and builders

A value type is written with `of(…)`, which takes its required fields — `AgentDefinition.of(name, model)`,
`LlmConfig.of(name, provider, model)` — and a `with…` method for each other field, which returns a
changed copy; a missing required field is refused, naming every one that is missing. A runtime is
built with a builder class of its own — `new SessionRuntimeBuilder()` —
because that builder lives in a module of its own, apart from the runtime's API.

The types of the Java API may grow in a minor release, and code written against them allows for it. An
enum may get a value (`TurnStatus`, `PermissionMode`, `Remember`), a sealed type a case (`TurnStreamEvent`
and the other event families, `ContentPart`), a record a component (`ModelRequest`,
`WorkflowRunRequest`). So a `switch` over an enum or a sealed type has a `default` branch, and a record is
built with `of(…)` and `with…` where it has them and read through its accessors — not through its
constructor or a deconstruction pattern. `ToolOutput` is closed: its three cases are all a tool call can
end in, and a fourth comes only with a major release.

`session.ask(message)` says the message, waits for the turn and returns
the answer, as `turnService().ask(sessionId, message)` does by id. A turn that ends without one — it stops to ask, runs out of output
tokens or is cancelled — is thrown as a `TurnNotCompletedException` rather than
returned as an empty answer, the same exception the loop's `ask` throws; its
outcome says which and lists what the turn asks. A turn that failed is thrown
as a `TurnFailedException`, whose `failure()` is a `TurnFailure` with a `kind` a
program can act on — `RATE_LIMITED` (try later), `MODEL_UNAVAILABLE` (the provider
is overloaded or down, after the config's retries and fallbacks),
`MODEL_NOT_CONFIGURED`, `ANSWER_NOT_GIVEN` (a turn asked for a typed answer ended without one that fits),
or `OTHER` for anything the runtime does not tell apart —
and the `message` the turn keeps as its error. `model(LlmConfig...)` is the model of a program
that states its configs in code, any provider's, through our models: an agent runs on
the config its model settings name, one that names none on the first; it needs
`mc-llm-model-standard` on the class path, which the builder does not bring, and closing the
runtime ends the model's HTTP client.

The long way, for a program that keeps several models:

```java
try (LlmGatewayBundle llm = new LlmGatewayBuilder()
             .config(LlmConfig.of("gpt", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                     .withApiKey(key))
             .build();
     SessionRuntime runtime = new SessionRuntimeBuilder()
             .chatGateway(llm.chatGateway())  // an LlmChatGateway built elsewhere
             .defaultModel("gpt")             // the config of an agent that names none
             .tool(weather)
             .build();
     SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
    System.out.println(session.run(SessionTurnRequest.text("Weather?")).text());
}
```

## What the builder takes

| Call | What it sets |
|---|---|
| `model(LlmConfig...)` / `chatGateway(LlmChatGateway)` with `defaultModel(String)` / `modelGateway(ModelGateway)` | the model the turns ask, one of the three ways; needed unless a plugin provides one. Configs in code through our models, a gateway built elsewhere, or the loop's port written by the program. An agent whose model settings name none runs on the default model (the first config, or the one `defaultModel` names), so it is stated once. Two of the three ways together, or `defaultModel` with `modelGateway`, fail at `build()` |
| `agent(…)`, `tool(…)`, `skill(…)` | agents the session's agents find by name — a sub-agent a caller names, a reviewer — tools and skills, handed over in code. The agent that answers in a session is the one it is opened with (`SessionSpec.of(agent)`), which needs no `agent(…)`; `agent(…)` is only on `AgentLoopBuilder`, where it is the agent the loop runs |
| `toolResolver(…)` | where tools come from besides the ones handed over one by one: the same `ToolResolver` a bare loop takes, or a `SessionToolResolver` for tools that depend on the session; closed with the runtime |
| `builtInTools(BuiltInTools.in(workspace))` | our tools — bash, files, web — below a working directory; an agent is offered the ones it names. In a session opened with a working directory (`SessionSpec.of(agent).inDirectory(path)`) they work there instead, so `builtInTools(BuiltInTools.all())` is enough when every session names its own; without one they work below the user's home. What they read is a `setting(…)` like any plugin's: `setting(WebSearchToolFactory.API_KEY, key)`; without it `web_search` is not offered. Needs `mc-agent-loop-tools` and the tool modules |
| `mcpServer(McpServer…)` | the tools of MCP servers; needs `mc-agent-tools-mcp` |
| `skillResolver(…)`, `agentResolver(…)`, `skillDirectory(Path)`, `agentDirectory(Path)` | skills and agents from elsewhere than code — a directory of `SKILL.md` files, a directory of agent files — through the same `SkillResolver` and `AgentResolver` a bare loop reads |
| `inputGuard(…)`, `outputGuard(…)` | what is checked before a message reaches the model and before an answer leaves. A refused message throws a `TurnRefusedException` from `run`, `submit` and `ask`, whose `reason()` is what the guard said; like the loop's `TurnFailedException` and `TurnNotCompletedException` it is a `TurnException`, and the REST APIs answer it with 400 as before. An input guard reads the text with `request().text()`; an output guard changes the answer with `answer.withText(…)`, which keeps its id and metadata |
| `permissionRule(PermissionRule…)`, `permissionMode(mode)` | whether a tool call runs, asks first or is refused (`PermissionRule.allow/ask/deny(tool)`, see [who may call a tool](./approvals.md#which-calls-ask)); stated the same way as on `AgentLoopBuilder`. `permissionMode(mode)` is the plugin setting `PermissionPlugin.PERMISSION_MODE` (`agent.tools.permission-mode`), which a `setting(…)` or a setting source can give as well |
| `promptRenderer(…)` | how instructions written as templates become what the model reads — `new PebblePromptRenderer()` of `mc-agent-loop-pebble`; without one instructions are read as written |
| `promptVariable(name, value)` | a value the instructions may name, asked whenever they are rendered — the date, the user's name; as on `AgentLoopBuilder` |
| `approvalMemory(…)` | where "allow for this session" is remembered; in memory by default |
| `dataDirectory(Path)` / `setting(PersistenceSetting…)` | the sessions on files under the directory, or where the `PersistenceSetting` says — memory, files or Postgres, for every store or one ([Choosing where data is stored](./persistence/index.md)); the turns' task queue stays in memory unless `task-queue.persistence` says otherwise: `file` with `FileTaskQueuePlugin` installed (`setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)`) |
| `setting(Setting, value)` | a plugin's or tool's setting in code, such as `setting(SubAgentPlugin.MAX_DEPTH, 3)` — what an installation sets in its properties (`mindconnect.agent.sub-agents.max-depth`), ahead of every setting source; `null` leaves it to the sources and the default. Many values at once come from a `SettingSource` (`SettingSource.of(map)`), given with `settingSource(source)` or provided in the registry handed to `registry(…)`; `registry.settings()` lists every setting the plugins declared or the tools read (`SettingsDemo`) |
| `plugin(…)` | anything else, see below — one hook without a class of its own with `Plugin.around(point, hook)`, `Plugin.before(…)`, `Plugin.after(…)`, and services without one with `Plugin.of(name, registry -> registry.provide(type, factory))`; also the scope of a host that serves several namespaces (a `ScopeSupplier`), a task queue of its own (a `TaskQueue`), sessions on files or in Postgres (`FileSessionRepositoryPlugin`, `PgSessionRepositoryPlugin`) or in a store of the program's own (see [a store of your own](./persistence/custom-store.md)), or the turns' queue on files (`FileTaskQueuePlugin`, used where `task-queue.persistence=file`): each is a service a plugin provides in place of the in-memory default |
| `registry(PluginRegistry)` | the registry the plugins are installed in, for a host that asks it for what the plugins provide; started and closed by the runtime ([the registry of a runtime](./plugins.md#the-registry-of-a-runtime)) |
| `without(Class)` | leaves a default capability out |

An agent is offered only the tools it names, so a tool handed to `tool(…)` that no agent names would
be left out without a word; the builder logs one warning at the first turn naming such tools
(`UnnamedToolWarning`), with the `withTools(…)` line that fixes it.

The default capabilities, each a plugin: skills, tool search, sub-agents
(`run_agent`, `run_agents`, `list_agents`), permissions and input and output
guards from the session core, `mc-agent-session`, which also gives every template
the plain facts (`agent_name`, `user_id`, `session_id`, `tools`); the date and time
(`DateTimePlugin`), [memory](./memory.md), response reviewers and session
titles from `mc-agent-plugins-standard`. The order they are installed in, and how a plugin of the
program takes the place of a default of its class, is on
[Plugins and the plugin registry](./plugins.md#install-order).

## What an installation adds

A runtime that keeps its agents, sessions and LLM configurations, reads the
tools from the classpath and serves several users is the same builder with
more plugins. They live in the session modules (`mc-agent-session-file`, `-pg`, and
`mc-agent-plugin-llm`, `-toolregistry`, `-filestore`, `-jtokkit`), in the areas' store modules and in `mc-agent-management`:

| Plugin | Brings |
|---|---|
| `File…`, `Pg…RepositoryPlugin` of each area, `LlmConfigPlugin` with `FileLlmConfigPlugin`, `PgLlmConfigPlugin` | the repositories the others ask for, in memory where none is installed — LLM configs and prices (with their services and credentials encrypted), messages, sessions, agents, skills, traces, todo lists, the users' memory, workflows — on files under a data directory, in memory, or in one Postgres database; one plugin per area and place, each from the area's own module |
| `LlmGatewayPlugin`, `ModelGatewayPlugin` | the stored LLM configurations as models: a gateway per provider family behind one chat that routes by the configuration's name, embeddings, transcription — and the loop's model port over it with a key, a trace of every provider call — and the runtime's model on top |
| `ToolRegistryPlugin` | the tool registry over the `mc-agent-tools-*` modules on the classpath, less the tools switched off, with the operator's settings laid over them; a tool asks its environment for a service of the runtime, a service of the host, or a setting |
| `FileStorePlugin` | the file store uploads go into, the vector stores, and the reader that hands a model the bytes of a file |
| `ManagementPlugin` | `AgentManagement` and `SessionManagement` over the stores, the stored agents as the agents found by name, a session's status (`IDLE`, `BUSY`, `NEEDS_APPROVAL`, `NEEDS_INPUT`) and what a user is told about their sessions (`SessionManagement.listen`) |
| `DirectoryPlugin` | each user's home, the directories a session may work in, and what the model is told about them |
| `SkillSourcePlugin` | [skills](./skills.md) from the project, the user's directory (`SkillFilePlugin` of `mc-agent-session-directory`) and the store, in that order |
| `JtokkitTokenizerPlugin` | token counts from a tokenizer instead of an estimate |
| `AttachmentPlugin`, `ToolResultPlugin`, `TodoPlugin`, `UserMemoryPlugin` | files attached to a session, cutting long tool results and reading them again, the todo list, what agents remember about a user |

The stores work in the namespace of the call: they ask the registry for the
`ScopeSupplier`, which the host provides as a service. Every area keeps its
things in memory unless a store plugin says otherwise, so a runtime in the
process needs no store plugin at all. A runtime with stored LLM configurations,
the management and the tools on the classpath is put together like this:

```java
PluginRegistry registry = new DefaultPluginRegistry();
SessionRuntime runtime = new SessionRuntimeBuilder()
        .registry(registry)                                  // the demo asks it for the management
        .plugin(environment)                                 // provides the ScopeSupplier, the model bundle, the tool settings
        .plugin(new LlmConfigPlugin())
        .plugin(new LlmGatewayPlugin())
        .plugin(new ModelGatewayPlugin())
        .plugin(new LlmCallTracePlugin())
        .plugin(new ToolRegistryPlugin())
        .plugin(new ManagementPlugin())
        .plugin(new TodoPlugin())
        .plugin(new UserMemoryPlugin())
        .build();                                            // the tools bind their providers as it starts
registry.get(LlmConfigRepository.class).save(config);
registry.get(AgentManagement.class).create(ManagedAgent.of(definition));
```

The plugins, in the one order the server installs them too — the Spring starter builds its runtime
with `ManagementRuntimeBuilder` ([Many users and namespaces](./many-users.md)): `MigrationPlugin`,
`LlmCallTracePlugin`, `ToolRegistryPlugin`, the directory plugins switched on, `ManagementPlugin`,
the editing plugins (`AgentEditingPlugin`, `SkillEditingPlugin`, `VectorStoreEditingPlugin`),
`AccessPlugin`, `SessionRetentionPlugin`, `AttachmentPlugin`, `ToolResultPlugin`, `TodoPlugin`,
`UserMemoryPlugin`, the turns' task queue `FileTaskQueuePlugin` (used where `task-queue.persistence=file`), the tool settings on files
(`FileToolRepositoryPlugin`, where the persistence is on files), `NamespacePlugin`, `UserPlugin`,
`CredentialsPlugin` with `CredentialsJsonPlugin`, then the program's own `plugin(…)`. The stores of
each area (sessions, agents, skills, traces, todo lists, user memories, the migration log,
namespaces, users, credentials) are found on the class path and installed earlier, with the session
runtime's plugins ([install order](./plugins.md#install-order)). Deleting a namespace removes
its folder below the data directory, as on a server. The data of each namespace is migrated to the
library's version the first time the namespace is bound after the build (`migrations.enabled`).

What a plugin is and the registry it is installed in — services, contributions, hooks, settings,
start and close — is on [Plugins and the plugin registry](./plugins.md); every hook point on
[Hook points](./hook-points.md); the steps of writing one on
[Guards and hooks](./guards-and-hooks.md#writing-a-plugin).
