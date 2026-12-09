---
title: The levels compared
description: What the loop, the session runtime, the directory builder, the management runtime and the Spring starter can each do, capability by capability.
---

# The levels compared

The runtime comes in three levels, each built on the one before: the **loop**
runs one agent turn and leaves the conversation to the program, the
**session** runtime runs those turns in sessions it keeps, and the
**management** runtime adds users, namespaces, stored agents and a tool
registry around the sessions. Two entries sit beside them: the **directory**
builder is a session runtime whose set-up comes from a home and a project
directory, and the **Spring starter** is the management runtime as beans,
configured by `mindconnect.*` properties. Which one to take for which program
is on [Which entry point when](./entry-points.md); this page says what each
can do. For the loop without sessions see [The bare agent loop](./agent-loop.md).

```text
Loop (AgentLoopBuilder) → Session (SessionRuntimeBuilder) → Management (ManagementRuntimeBuilder)
                            └ beside it: Directory           └ beside it: Spring starter
                              (DirectorySessionRuntimeBuilder)  (mc-agent-starter-session)
```

In the tables, "same" means as in the column to the left. The session column
shows what `SessionRuntimeBuilder` brings with its methods and default
plugins; most parts of management can also be installed into it one by one
with `plugin(...)` ([What an installation adds](./embedding.md#what-an-installation-adds)).

## Containers and services

A runtime is a container; the API is what it hands out. What `build()` returns is what
a program holds and closes; the work is done on the handles and services it hands out:

| Container | Hands out |
|---|---|
| `AgentLoop` | nothing: the loop is its own API (`run`, `resume`, `ask`, `cancel`) |
| `SessionRuntime` | `openSession(spec)` and `findSession(sessionId)` — a `SessionHandle` on one session: ask, run, stream, answer, steer, cancel, listen, fork — and, by session id for hosts, `sessionService()` — open a session, find one, read what was said in it, hear what happens in it — and `turnService()` — run a turn, answer what it asks, say something into it, cancel it |
| `ManagementRuntime` | `in(scope)`, the runtime seen from one namespace and user, and `current()`, the same seen from the calling thread's scope — a `ScopedManagement` with `agentManagement()`, `sessionManagement()`, `ownToolService()`, `openSession(…)` and `findSession(…)` (a `ManagedSessionHandle`), `listen(…)` — and the installation-wide `userService()`, `userToolService()` and `namespaceService()` |

A program that holds a session takes its handle; a host that serves many sessions by id takes the
service it needs — a class that asks questions takes the `TurnService` — and keeps the runtime where
it is built and closed. A method named `get…` yields what it
names — a list, which may be empty, or the thing itself, else an exception —
and what `find…` looks for may be absent: it answers an `Optional`.

The short way through a turn that may ask for something, on every level with
sessions, is the `SessionHandle` of `openSession(spec)`, or of `findSession(sessionId)` for a session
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
does the same for any session by id ([embedding](./embedding.md)).

## Conversation and models

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Who keeps the conversation | the program: a `TurnJournal` (`InMemoryTurnJournal` or its own) | the runtime: in memory; on files with `dataDirectory(...)`; in a store of its own with `store(...)` | the runtime, on files in `<home>/data` | the runtime, on files under `dataDirectory(...)` (required); `store(...)` for memory or Postgres | `mindconnect.persistence`: `file` (default), `postgres`, `memory` |
| What of the conversation a model call is sent | all of it but what its calls asked, every call: the loop has no memory plugin, so a long conversation grows until it no longer fits the model's window | the [memory](./memory.md) plugin fits it into the model's window: `compact` unless the agent's `memory` setting says otherwise | same | same | same |
| Models | `model(LlmConfig...)`, one or several; or `chatGateway(...)`, `modelGateway(...)` | same | same | same | `mindconnect.llm.configs.<name>` beside the stored configs; a stored one of the same name wins |
| Default model | `defaultModel(name)`, else the first config | same | same; the `model` of `<home>/settings.json` lies over it | same as session | `mindconnect.llm.default-config`, else the only config of the file |
| Model per agent (required) | `AgentDefinition.of(name, configName)` | same | same | same | same |
| Instructions as templates | `promptRenderer(...)`, `promptVariable(...)` | same | same | same | Pebble, with `mc-agent-loop-pebble` (in the bundle) |

## Tools

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Annotated methods (`@ToolMethod`) | `tool(MethodTool.of(object::method))`, `toolResolver(MethodToolResolver.of(object))` | same | same | `tool(MethodTool.of(...))` | a bean with `@ToolMethod` methods |
| `Tool.of(...)` | `tool(...)` | same | same; wins over a built-in tool of the same name | `tool(...)`: a tool of the registry; `build()` fails on a clash with a class-path tool | a `Tool` bean |
| Built-in tools (bash, files, web) | `builtInTools(BuiltInTools.in(dir))`; `.only(...)` for a loop without an agent | `builtInTools(BuiltInTools.in(dir))` | all on, in each session's working directory | all on, in each session's working directory; with `userHomes()` only as tools of the registry | tools of the registry (`userHomes()`) |
| Tools of the class path (`ToolFactory` by `ServiceLoader`) | through `builtInTools(...)` | same | same | the tool registry (`ToolRegistryPlugin`) | same |
| MCP servers | `mcpServer(McpServer...)` | same | `toolResolver(McpToolResolver.of(...))` | `plugin(new McpGatewayPlugin())`: registered once, switched on per user | `mc-agent-starter-mcp` (in the bundle) |
| Tool registry with operator settings | — | with `plugin(new ToolRegistryPlugin())` | not wired by this builder | yes: settings on files, `tools.disabled` | yes; the Admin UI's tool pages |
| Tools per user | — | with plugins (`ToolRegistryPlugin`, `UserPlugin`; `UserMcpDemo`) | not wired by this builder | `userToolService()` on the runtime, for any user; `in(scope).ownToolService()` for the scope's user | where the application has a `UserToolService` bean; the Admin UI's tool tab |
| How an agent names its tools | `withTools(...)` / `withToolBindings(...)` of `AgentDefinition` for the `turnAgent(...)`; with `instructions(...)` instead, every tool | `withTools(...)` for the agent a session is opened with | same | same, also on stored agents | same |
| An agent with no tool list gets | none of the program's tools; the skill and sub-agent tools where it has skills or sub-agents | same, and `tool_search` where it has deferred tools | same | same, plus the user's own tools and `view_attachment` once a file is attached | same as management |

## Tool bindings

What an agent says about one tool (`ToolBinding`), and where it takes effect.

| Binding | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Ask before every call (`withNeedsApproval(true)`) | yes, for the `turnAgent(...)` | yes (`PermissionPlugin`) | yes | yes | yes |
| Deferred until searched for (`ToolBinding.deferred`) | — (offered like any other) | yes (`ToolSearchPlugin`, a default plugin) | yes | yes | yes |
| A name of its own for another tool (`forTool`), fixed parameters (`withFixedParameter`), required parameters (`withRequiredParameter`), a description of its own (`withDescription`) | yes, for every tool of the builder and for the skill and sub-agent tools; `build()` fails when such a binding names a tool there is not | yes, for the tools of `tool(...)`, `toolResolver(...)`, `mcpServer(...)` and `builtInTools(...)`, for the tools a plugin brings of its own (`skill`, the sub-agent tools, `fetch_tool_result`, `tool_search`, `view_attachment`, `ask_user`) and with `plugin(new ToolRegistryPlugin())` for the tools the registry resolves; without the registry a tool no source has fails the agent's first turn, with it the tool is left out (info line when switched off, warning when no source has it) and the turn runs | same | yes (the tool registry resolves the tools); a tool switched off or missing is left out of the offer, logged once per agent and tool, and the turn runs | yes, as management |
| Result limit (`withMaxResultChars`) | — (fails `build()`: a loop does not page results) | with `plugin(new ToolResultPlugin())` | same | yes | yes |

## Approvals and questions

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Permission rules: deny before ask before allow; a rule names a tool, never an alias; the permission mode for what no rule decides ([the decision](./embedding.md#which-calls-ask)) | `permissionRule(...)`, `permissionMode(...)` | same, and the rules of plugins (`PermissionRuleSource`) | same, and `settings.json` of the home and the project; the project may only narrow | same as session; `settings.json` with `settingsFiles(dir)` or `home(dir)` | `PermissionRule` beans, `mindconnect.agent.tools.permission-mode` |
| "Allow for this session" remembered, by tool | in the loop object, until it is closed | with the session; `approvalMemory(...)` to replace | with the session | with the session; `approvalMemory(...)` | with the session |
| Time limit for an approval | — | `agent.approval.time-limit`, default 10 minutes, negative for none | same | same; in `mc` 7 days (`MC_APPROVAL_TIME_LIMIT`) | `mindconnect.agent.approval.time-limit` |
| Questions to the user (`ask_user`) | `tool(new AskUserTool())`, named by the agent | built in; the agent names `ask_user` | same | same | same |

## Sub-agents and review

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Sub-agents (`withSubAgents(...)` of the agent, tool `run_agent`) | `agent(...)`, `agentDirectory(...)`, `agentResolver(...)`; each runs as a loop of its own, its conversation in memory | same, each in a session of its own under the caller's; `send_to_agent` continues it | same, plus `<home>/agents` and the project's `.mindconnect/agents` | `agent(...)`, stored agents, `userAgents(dir)`, `projectAgents()` | stored agents, `AgentDefinition` beans |
| Sub-agents in the background (`"background": true`) | — | yes | yes | yes | yes |
| Reviewer of the final answer | — (the program may pass an `AgentRoundAdvisor` in `TurnContext`) | agents named in the metadata `reviewers` (`ResponseReviewPlugin`, default) | same | same | same; the Admin UI's agent form |

## Skills

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Skills in code | `skill(...)` | same | same | same | `SkillDefinition` beans |
| Skills from directories (`SKILL.md`) | `skillDirectory(path)`, `skillResolver(...)` | same | `<home>/skills`, the project's `.mindconnect/skills`, `skillDirectory(...)` | `skillFiles(dir)` or `home(dir)` | the user's directory (`agent.skills.user-dir`) and the project's (`userHomes()`) |
| Stored skills | — | — | — | on files; no method on `ManagementRuntime` | `SkillRepository` bean; the Admin UI |

## Running a turn

On the levels with sessions the methods below are those of the `TurnService`, by turn or session id;
a `SessionHandle` does the same for its own session without the id. On the management level the
handle comes from `runtime.in(scope).openSession(…)`, and whoever works by id takes
`runtime.get(TurnService.class)`.

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Events | `TurnStreamEvent` (`AskingLlm`, `TextDelta`, `Thinking`, `ToolCallStarted`, `ToolCallResult`, `ToolCallFailed`, `MessageWritten`, `TurnUsage`), `ApprovalRequested`, `InputRequested` — to the listener in `TurnContext` | a `TurnEvent` for each whole step — the loop's but its pieces, and `SessionStreamEvent` (`Steered`, `ApprovalResolved`, `Waiting`, `Resumed`, `SubAgentStarted`, `SubAgentDone`, `Done`, `Failed`, `Cancelled`, a plugin's `Other`) — a `TurnDelta` for each piece of text or thinking, and `SessionLifecycleEvent` (`Opened`, `Renamed`, `StatusChanged`, `Deleted`): to the `TurnListener` of `turnService().submit(request, listener)` and the `SessionListener` of `sessionService().listen(sessionId, listener)` ([who hears what](./embedding.md#listening)) | same | also `sessionManagement().listen(user, …)`: the lifecycle of a user's sessions | same; over SSE in the REST API |
| The answer's text | `TurnOutcome.text()`, `loop.ask(…)` | `Turn.text()` (empty without an answer), `turnService().ask(sessionId, message)` | same | same | same |
| The answer as a Java value ([below](#the-answer-as-a-value)) | `loop.ask(conversation, question, Type.class)` | `session.ask(question, Type.class)`; by id `turnService().ask(sessionId, question, Type.class)` | same | `in(scope).openSession(agentName).ask(question, Type.class)` | same, on the `ScopedManagement` bean |
| Following a turn ([embedding](./embedding.md#listening)) | — | `submit(request, listener)`: the `TurnListener` hears the turn and the sub-agents it waits for to the turn's end, and `waiting(turn)` and `ended(turn)` carry the turn; `listen(turnId, listener)` puts one on a turn that exists, before it is answered; `findTurn(turnId)` says how a turn stands, `awaitStandstill(turnId)` waits for it | same | same | same |
| Steering a running turn | a `SteeringInbox` in `TurnContext`, filled by the program | `steer(turnId, content)`, which returns a `Steering`; an accepted message is never lost | same | same | same |
| Follow-up queued behind the running turn | — | `run(…)` or `submit(…)` while a turn runs | same | same | same |
| Cancel | `loop.cancel(turnId)` | `cancel(turnId)` | same | same | same |
| Turn waiting for an answer, same process | `loop.resume(turn, answers)` with the same journal: the question is a message there, the answer is written onto it | `resume(turnId, answers)`, which waits; `submitResume(turnId, answers)` and, for whatever waits in the session tree, `submitResume(sessionId, answers)`, which return what arrived (`AnswerDelivery`) | same | same | same |
| Turn waiting for an answer, after a restart | with a `TurnJournal` that outlives the process: a loop made anew resumes the turn from it | with `dataDirectory(...)` and `plugin(new FileTaskQueuePlugin())` | — (the queue is in memory) | yes, on files; one process per data directory | `mindconnect.task-queue.persistence=file` or `postgres` |
| Finished turns cleaned up | — | their task-queue records are forgotten after `task-queue.retention`: 1 hour by default, in memory, on files and in Postgres; `0` keeps them | same | same | `mindconnect.task-queue.retention`, same default |

### The answer as a value

The answer comes as a value of a type at every level: the loop's `ask` takes the
type, so does a session handle's `ask`, and a request run by id asks for it with `withAnswerType` and
its turn gives it with `answer(Type.class)`:

```java
record Stock(String item, int count, List<String> warehouses) { }

Stock fromLoop = loop.ask(conversation, "How many desks are in stock?", Stock.class);
Stock fromSession = session.ask("How many desks are in stock?", Stock.class);       // a SessionHandle
TurnRequest request = TurnRequest.text(sessionId, "How many desks are in stock?").withAnswerType(Stock.class);
Stock byId = runtime.turnService().run(request).answer(Stock.class);
Stock fromManagement = management.in(scope).openSession("clerk").ask("How many desks are in stock?", Stock.class);
```

The type is a record, or a class with a no-argument constructor, of `String`,
`int`, `long`, `double`, `boolean`, enums, lists and further such types; every
component is required but one declared `Optional`. Another type fails at once
with an `IllegalArgumentException` that names the part.

- **How the model gives it.** The turn is offered one more tool,
  `structured_output`, whose parameters are the type's JSON schema, and is told
  to give its answer by calling it. Until then the turn runs as any other: the
  agent's tools, its sub-agents and its skills work as usual. A tool is how
  every provider of the gateway can be asked for a fixed form, so the program
  does not care which model answers; the call runs nowhere and needs no
  approval, and the agent does not have to name the tool.
- **What is stored.** The schema rides on the user's message (metadata
  `answerSchema`), so a turn resumed after an approval or a restart still
  knows it. The answer is the turn's final message, as JSON text; the session
  goes on from it as from any other answer.
- **An answer that does not fit.** Arguments that do not fit the schema are
  the call's error, with what is wrong, and the model tries again in the same
  turn, as after any failed tool call — up to the agent's round cap, whose last
  call can call no tool, the answer tool included, and so ends as a plain-text
  answer would (`ANSWER_NOT_GIVEN`). An answer
  in plain text is followed by one reminder within the turn (a user message
  the runtime writes); a second one ends the turn, and `ask` or `answer(Type.class)` throws a
  `TurnFailedException` of kind `ANSWER_NOT_GIVEN` naming the turn and what it
  said instead.
- **A turn that does not end.** As with `ask` for text: a turn that waits for
  an approval or a question, runs out of output tokens or is cancelled is thrown as
  a `TurnNotCompletedException` with its outcome, and a failed turn as a
  `TurnFailedException`. A turn that goes on after its approval is answered still gives its
  answer through the tool; its `text()` is then the answer's JSON.

## Sessions

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Open | — | `openSession(SessionSpec.of(agent))`, a `SessionHandle`; by id `sessionService().open(…)` | same; `SessionSpec.of(agent).inDirectory(project)` | `in(scope).openSession(spec)`, and on a stored agent `in(scope).openSession(agentName)`: a `ManagedSessionHandle` that keeps its namespace and user | same, on the `ScopedManagement` bean |
| List | — | `sessionService().getSessions(userId)` | same | `in(scope).sessionManagement().getSessions(user)`, with title and status | same; REST, Admin UI |
| Fork | — | `session.fork()`, a handle on the copy; `sessionService().open(SessionSpec.forkOf(session))`, as a child with `.childOf(session.id())` | same | `session.fork()` of a `ManagedSessionHandle`; `sessionManagement().fork(id)`, `forkAsChild(id)` | same |
| Child sessions | — | sub-agents' sessions and forks as children; `sessionService().listen(sessionId, …)` hears them, `getUsageIncludingChildSessions(id)` counts them | same | also `sessionManagement().getChildren(id)`, `getDescendants(id)` | same |
| Edit and delete | — | — (`getMessages(id)` reads) | — | `deleteFrom(id, sequence)`, `deleteFrom(id, messageId)`, `deleteRange(id, from, to)` (refused for what a turn that has not ended wrote), `delete(id)` (cancels the session's unfinished turns), `changeAgent(id, agent)` | same |
| Deleted after a time without activity | — | — (the session level has no delete) | — | `sessions.retention` (`SessionRetentionPlugin.RETENTION`); unset, 24 hours for sessions in memory, never for sessions on files or in Postgres | `mindconnect.sessions.retention`, same defaults |
| Images and documents | `TurnMessage.user(List<ContentPart>)` | `turnService().run(TurnRequest.of(sessionId, List<ContentPart>))` | same | same, and `attachFile(id, attachment)` for the whole session | same |
| Usage and cost | `TurnOutcome.usage()`, the `TurnUsage` event | `sessionService().getUsage(id)`, `getUsageIncludingChildSessions(id)`; cost with `LlmCostService` | same | same | same; the Admin UI shows usage and cost |
| Title | — | found after the first turn (`SessionTitleGeneratorPlugin`) | same | same, and `rename(id, title)` | same |
| Status | `TurnOutcome.status()`: `COMPLETED`, `INCOMPLETE`, `CANCELLED`, `WAITING`, `INTERRUPTED` | `turnService().getSessionStatus(id)`: `IDLE`, `BUSY`, `NEEDS_APPROVAL`, `NEEDS_INPUT`, told to a `SessionListener` as `StatusChanged`; `turnService().awaitIdle(id, timeout)` | same | the same status kept with the session: `ManagedSession.status()` | same |

## Extending

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Guards | — | `inputGuard(...)`, `outputGuard(...)` | same | same | a `Plugin` bean that contributes a `GuardResolver` |
| Hooks (`SessionHook`: `TURN_INPUT`, `TURN_AGENT`, `INSTRUCTIONS`, `TOOL_OFFER`, `MODEL_CALL`, `TOOL_CALL`, `ANSWER`, `TURN_END`, `INTERRUPTION_ANSWER`) | — | in a plugin: `plugin(...)` | same | same | `Plugin` beans |
| Plugins | — | `plugin(...)`, `without(...)`, `registry(...)` | `plugin(...)`, `without(...)` | `plugin(...)`, `without(...)`, `registry(...)` | `Plugin` beans |
| Settings | `setting(...)`, read by the built-in tools only | `setting(...)` for any plugin's or tool's setting | same, but the home's locations follow `home(...)` | same as session | `mindconnect.<key>` properties |

## Files around a session

| File | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| `AGENTS.md` | — | — | the home's and the project's | `instructionFiles(dir)` or `home(dir)` | the user's directory (`agent.instructions.user-dir`) and the project's (`userHomes()`) |
| Skills | see [Skills](#skills) | | | | |
| Agent files | `agentDirectory(...)` | same | the home's `agents/`, the project's `.mindconnect/agents`, `agentDirectory(...)` | `userAgents(dir)`, `projectAgents()`, or `home(dir)` | the project's (`userHomes()`) |
| `settings.json` | — | — | the home's and the project's | `settingsFiles(dir)` or `home(dir)` | not installed by the starter |

## Installation

| Capability | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Users | — | a user id per session (`SessionSpec.of(user, agent)`), no user store | one user, `SessionSpec.LOCAL_USER` | `userService()` | same |
| Namespaces | — | — | — | `namespaceService()`; a folder per namespace | per request (`mc-agent-starter-namespace`) |
| A call in a scope | — | — | — | `in(scope)`, a view that works in the scope, and `current()`, one that follows the calling thread's; `runIn(scope, body)`; `scope(ScopeSupplier)`; a session handle keeps the scope it was opened in | the scope bound per request |
| Stored agents | — | — | — | `agentManagement()`: create, update, copy, delete; a stored agent carries a change counter that an update must match | same; REST, Admin UI |
| Migrations of stored data | — | — | — | when a namespace is first used (`migrations.enabled`) | same |

## Dependencies and surfaces

| | Loop | Session | Directory | Management | Spring starter |
|---|---|---|---|---|---|
| Declare (from `mc-bom`) | `mc-agent-bundle` | `mc-agent-bundle` | `mc-agent-bundle`, `mc-agent-session-directory-builder` | `mc-agent-management-bundle`; MCP: `mc-agent-mcp-bundle` | `mc-agent-starter-bundle`; Postgres: `mc-agent-starter-postgres` |
| Spring | no | no | no | no | yes |
| REST and SSE | — | — | — | — | `mc-agent-api-app`, under `/api` |
| OpenAI Responses API | — | — | — | — | `mc-agent-admin-ui-app`, `POST /v1/responses` |
| Admin UI, chat UI | — | — | — | — | `mc-agent-admin-ui-app` |
| Command line | — | — | — | `mc` (`mc-agent-command-app`), on `home(...)` | `mc-agent-cli` |

## The same thing at each level

An agent with an annotated tool answers a question the model cannot know.
Each program below is a demo class with lines removed (package, imports,
Javadoc, private constructor, and what the text says); the loop and the
session program are the same warehouse at two levels.

**Loop** — `ToolAgentLoopDemo` in
[`mc-agent-loop-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-loop-demo).
The loop names no agent, so it may use every tool, and the program holds the
conversation:

```java
public final class ToolAgentLoopDemo {

    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) {
        Warehouse warehouse = new Warehouse();
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .instructions("You answer questions about the warehouse in one sentence. Use the tools.")
                .tool(MethodTool.of(warehouse::inStock))
                .build()) {
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            System.out.println(loop.ask(conversation, "How many chairs and desks are in stock?"));
            System.out.println(loop.ask(conversation, "And how many of both together?"));
        }
    }
}
```

**Session** — `SessionDemo` in
[`mc-agent-session-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-session-demo).
An agent names its tool, and the runtime keeps the conversation of the
session the program holds as a `SessionHandle`. For the same length the program gets a session it can list,
fork, follow, steer, and keep across a restart with `dataDirectory(...)`:

```java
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

**Management** — `ToolBindingDemo` in
[`mc-agent-management-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-management-demo),
with the lines that print what the model is offered removed. The agent is
stored in the installation, the session belongs to a user and runs on the
stored agent as it was when the session began, and everything is on files under the data directory, a waiting
turn included. The agent uses the one tool twice, each time under a name of
its own and with a parameter fixed in advance — what only a level with the
tool registry applies:

```java
public final class ToolBindingDemo {

    static final UserId ADA = UserId.of("ada");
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
    static final String QUESTION = "When does the office lease end, and what did we pay Nordlicht in 2025?";

    private static final Map<String, List<String>> ARCHIVE = Map.of(
            "contracts", List.of("Lease of the Bremen office with Hafenbau GmbH, ends 31 March 2027."),
            "invoices", List.of("2025: Nordlicht, 48 vacuum flasks, EUR 1,920.", "2024: Nordlicht, 20 flasks, EUR 800."));

    @ToolMethod(name = "search_archive", description = "Searches one collection of the archive.")
    static String searchArchive(@ToolParameter("contracts or invoices") String collection,
                                @ToolParameter("what to look for") String query,
                                @ToolParameter("only entries of this year") Optional<String> year) {
        return ARCHIVE.getOrDefault(collection, List.of()).stream()
                .filter(entry -> year.map(entry::startsWith).orElse(true))
                .reduce((one, other) -> one + "\n" + other).orElse("Nothing found.");
    }

    public static void main(String[] args) throws IOException {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("tool-binding-demo"))
                .tool(MethodTool.of(ToolBindingDemo::searchArchive))
                .build()) {
            System.out.println(run(runtime));
        }
    }

    static String run(ManagementRuntime managementRuntime) {
        ScopedManagement ada = managementRuntime.in(Scope.local().withUser(ADA));
        ada.agentManagement().create(ManagedAgent.of(CLERK));
        try (ManagedSessionHandle session = ada.openSession(CLERK.name())) {
            System.out.println("> " + QUESTION);
            return session.ask(QUESTION);
        }
    }
}
```

The Spring starter needs less code than any of them: the tool is a bean, and
the application injects the `ScopedManagement` bean (`SpringBootDemo` in
[`mc-agent-spring-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-spring-demo),
shown on [Spring Boot starter](./spring-starter.md#the-beans-the-starter-reads)).

## When to move up a level

- You store the messages yourself and now want restarts to keep them, or want to list and fork conversations → **session**.
- A turn waits for an approval and must outlive the process → **session** with `dataDirectory(...)` and `FileTaskQueuePlugin`, or **management**.
- You want a person to steer a running turn, queue a follow-up, or have sub-agents work in the background → **session**.
- The set-up should come from `AGENTS.md`, skills, agents and `settings.json` in a home and a project, as for a coding agent → **directory**.
- Several users or tenants, agents edited while sessions run on them, or tools switched on per user → **management**.
- The application is a Spring Boot service, or you want the REST API, the Admin UI or the Responses endpoint → **Spring starter**.

## Demos by level

Each demo is one class with a `main`; its class comment gives the command
line. The full list is the
[demo index](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo).

**Loop** — `mc-agent-loop-demo`, `mc-agent-loop-tools-demo`
- `ToolAgentLoopDemo` — the shortest loop program: one annotated tool.
- `ApprovalAgentLoopDemo` — an approval on the loop, the turn resumed with the program's journal.
- `AskUserAgentLoopDemo` — a question to the user on the loop.
- `BuiltInToolsAgentLoopDemo` — the shipped tools on a loop without an agent, picked with `only(...)`.

**Session** — `mc-agent-session-demo`
- `SessionDemo` — an agent with a tool in a session.
- `LoopAndSessionDemo` — what the session level adds to the loop.
- `ApprovalDemo` — a person approves a tool call before it runs.
- `RestartDemo` — sessions on files, and a turn that waits for an approval, across a restart.

**Directory** — `mc-agent-directory-demo`
- `ProjectDirectoryDemo` — a coding agent that reads the home's and the project's `AGENTS.md`, skills and agents.
- `CompanyHarnessDemo` — a company agent, an own tool, a skill, a rule and an audit plugin in one builder chain.
- `CompanyPolicyDemo` — company rules a developer's `settings.json` cannot loosen.
- `ParallelSessionsDemo` — several sessions of one user at once, heard by one listener.

**Management** — `mc-agent-management-demo`, `mc-agent-mcp-demo`
- `StoredAgentDemo` — a session keeps its stored agent as it began; a fork takes up the edited agent with the history.
- `ToolBindingDemo` — one tool used twice under names of its own, with parameters fixed in advance.
- `NamespaceDemo` — several namespaces with agents of the same name.
- `UserToolDemo` — a tool switched on for one user alone.
- `SessionStatusDemo` — a user's sessions with what each waits for, answered by session.
- `UserMcpDemo` — an MCP server registered once and switched on per user.

**Spring starter** — `mc-agent-spring-demo`
- `SpringBootDemo` — a running agent in a Spring Boot application.

## See also

- [Which entry point when](./entry-points.md) — the choice by use case
- [Embedding the runtime](./embedding.md) — the builders in detail
- [Spring Boot starter](./spring-starter.md) — the beans and properties
- [Modules](./modules.md) — what each bundle brings
- [Persistence](./persistence.md) — files, Postgres, memory, and turns on files
- [What is kept and what is cleaned up](./retention.md) — retentions and time limits
- [Creating a tool](./creating-a-tool.md) and [Built-in tools](./built-in-tools.md)
- [CLI and `mc`](./cli.md)
