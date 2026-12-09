---
title: Embedding the runtime
description: Build an agent runtime in plain Java with one builder — the engine, the default capabilities, and the plugins you add.
---

# Embedding the runtime

`mc-agent-session-builder` assembles a `SessionRuntime` without Spring: one
dependency and one builder, `SessionRuntimeBuilder`, that put the engine and the
default capabilities together in the process, with agents, tools and skills
handed over in code. What `build()` returns is the runtime API's port
`SessionRuntime` (`mc-agent-session-api`), a container. What a program works with is
what it hands out: `openSession(spec)` opens a session and hands out a `SessionHandle`, which
asks, runs, streams, answers, steers and cancels the session's turns without naming it each time;
`findSession(sessionId)` is the handle on a session that exists. For a host that serves many
sessions by id it hands out two services: the `SessionService`, which opens, finds and reads
sessions, and the `TurnService`, which runs, answers, steers and cancels turns. Closing the runtime
closes its handles and services. Application code is given the handle or the service it needs, not
the runtime ([containers and services](./levels.md#containers-and-services)).
A program takes the builder, with the model,
the built-in tools and the stores on files, as `mc-agent-bundle`; one installation
for several users as `mc-agent-management-bundle` (see
[Modules](./modules.md#dependencies--one-per-use-case)).

```java
Tool weather = Tool.of("get_weather", "The weather in a city.",
        Schema.object().prop("city", Schema.string()).require("city"),
        arguments -> "Sunny in " + arguments.get("city"));
AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")   // name and LLM config, both required
        .withDescription("Helps.")
        .withInstructions("You help.")
        .withTools("get_weather");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .tool(weather)
        .build();
     SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
    System.out.println(session.ask("Weather in Paris?"));
    System.out.println(session.ask("And in Rome?"));      // the same conversation
}
```

A value type is written with `of(…)`, which takes its required fields — `AgentDefinition.of(name, model)`,
`LlmConfig.of(name, provider, model)` — and a `with…` method for each other field, which returns a
changed copy; a missing required field is refused, naming every one that is missing. A runtime is
built with a builder class of its own — `new SessionRuntimeBuilder()` —
because that builder lives in a module of its own, apart from the runtime's API.

`session.ask(message)` says the message, waits for the turn and returns
the answer, as `turnService().ask(sessionId, message)` does by id. A turn that ends without one — it stops to ask, runs out of output
tokens or is cancelled — is thrown as a `TurnNotCompletedException` rather than
returned as an empty answer, the same exception the loop's `ask` throws; its
outcome says which and lists what the turn asks. A turn that failed is thrown
as a `TurnFailedException`, whose `failure()` is a `TurnFailure` with a `kind` a
program can act on — `RATE_LIMITED` (try later), `MODEL_UNAVAILABLE` (the provider
is overloaded or down, after the config's retries and fallbacks),
`MODEL_NOT_CONFIGURED`, or `OTHER` for anything the runtime does not tell apart —
and the `message` the turn keeps as its error. `model(LlmConfig...)` is the model of a program
that states its configs in code, any provider's, through our models: an agent runs on
the config its model settings name, one that names none on the first; it needs
`mc-llm-builder` and `mc-llm-model-standard`, optional in the builder, and closing the
runtime ends the model's HTTP client.

A program that answers what a turn asks on the spot — a tool that may not run unasked, or a
question to the user — gives `ask` an answerer. Each time the turn stops to ask, it answers every
interruption, and the turn goes on until it has an answer:

```java
String answer = session.ask("Delete the tmp files", interruption ->
        interruption.toolApproval().isPresent()
                ? InterruptionAnswer.approve(interruption.id())      // or reject(id, "Not now")
                : InterruptionAnswer.text(interruption.id(), "Yes")); // what the agent asked
```

The answerer runs in the calling thread, which waits for it. An answer the turn does not take, so
that it still asks the same, is thrown as a `TurnNotCompletedException`.

A program that answers later, or that says more than text, takes
`session.run(SessionTurnRequest)` (by id `turnService().run(TurnRequest)`): it waits until the turn stands still — completed, failed,
cancelled, or waiting for an answer with nothing of it working any more, so that it lists all it
asks — and returns the `Turn` as it stands then. What it asks is in `turn.interruptions()`, and
`session.resume(List.of(InterruptionAnswer.approve(id)))` answers and waits again, see
[Tools that need an approval](#tools-that-need-an-approval). `Turn.outcome()` and
`Turn.failure()` are `Optional`s: the outcome is there once the turn came to one, the
failure only for a turn that failed. A program that shows the turn as it goes takes
`session.submit(request, listener)`, which returns at once with the turn's id:

```java
TurnId turnId = session.submit(SessionTurnRequest.text("Weather in Paris?"), new TurnListener() {
    @Override public void event(TurnEvent event) {                     // a whole step
        if (event.event() instanceof SessionStreamEvent.SubAgentStarted called) {
            System.out.println("[" + called.agentName() + "]");
        }
    }
    @Override public void delta(TurnDelta delta) { System.out.print(delta.text()); }   // a piece, as it is written
    @Override public void waiting(Turn turn) {      // all the turn asks; here every one an approval
        session.submitResume(turn.interruptions().stream()
                .map(asked -> InterruptionAnswer.approve(asked.id())).toList());
    }
    @Override public void ended(Turn turn) { System.out.println(); }   // completed, failed or cancelled; told once
});
```

The `TurnListener` hears the turn to its end, through every wait for an answer, so
`submitResume` takes none; only `event` has to be written. A listener for a whole session,
whichever turn runs in it, goes to `session.listen(listener)` (by id
`sessionService().listen(sessionId, listener)`). Who hears
what, and what the events are: [Listening](#listening).

`run` waits for its own turn. A program whose sub-agents work in the background waits
for the whole session tree with `session.awaitIdle(timeout)`
([Waiting until the work is done](#waiting-until-the-work-is-done)). Below, `session` is a
`SessionHandle`, and `turnService` and `sessionService` are the runtime's two services, by id, for
hosts.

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

### Steering, follow-ups and turns under way

A program that lets its user talk while a turn runs, or comes back to a session
after a restart — here by id, as a host does; a `SessionHandle` has the same for its session as
`runtime.findSession(sessionId)`, `steer(text)`, `findTurn(turnId)`, `getMessages()` and `cancel()`:

```java
Optional<Session> stored = sessionService.findSession(sessionId);   // continue after a restart
TurnId turnId = turnService.submit(TurnRequest.text(sessionId, "Compare the vendors."), listener);
Steering steering = turnService.steer(turnId,                       // into the turn under way
        List.of(ContentPart.text("Skip vendor C, they went out of business.")));
Turn next = turnService.run(TurnRequest.text(sessionId, "Then summarise it in three lines."));  // in line behind it
Optional<Turn> turn = turnService.findTurn(turnId);                 // how a turn stands
List<TurnMessage> messages = sessionService.getMessages(sessionId); // what the session stored, oldest first
turnService.cancel(turnId);                                         // stop it; it ends cancelled
```

- `findSession(sessionId)` is empty when there is no such session; a session outlives the
  process only in a durable store (files, Postgres).
- A turn outlives the process only on a durable queue: with sessions on files
  (`dataDirectory(...)`), install `FileTaskQueuePlugin` too, and a turn
  waiting for an approval is found by `turnService.findUnfinishedTurn(sessionId)` after a
  restart and answered with `resume` (see [Persistence](./persistence.md#turns-on-files)).
- `steer` names the turn: the id `submit` returned, or the one
  `turnService.findUnfinishedTurn(sessionId)` finds. The turn reads the message — text, with
  an image or a document beside it — between two rounds: after the tool calls of the
  model's current answer are done and before the model is asked again; a model call under
  way is not interrupted (that is `cancel`). Every steering message waiting then goes in
  together, and each is told as a `steered` event, which carries its
  text. A turn that waits for an answer reads the message once it is answered; the message
  answers nothing. Steering messages are kept by the session store, so they survive a restart.
- `steer` returns `Steering.ACCEPTED` when the turn took the message. An accepted message
  is never lost: a turn that ends before reading it — cancelled, failed — hands it on as
  the session's next turn. `TURN_NOT_RUNNING` says the turn has ended and nothing
  happened; `run` is then the way (`SteeringDemo`).
- `run` while a turn of the session runs or waits stands in line behind it and waits that
  long: the turns of a session run one after the other. `submit` queues the same way and
  returns at once. Unlike a steered message, the turn under way never reads it (`FollowUpDemo`).
- `sessionService.getMessages(sessionId)` returns every message the session stored — the user's,
  the tool calls, what they asked and their results, the answers of all its turns — in order;
  `turnService.getMessages(sessionId, turnId)` those of one turn. A hook on
  `MODEL_CALL` changes what the model reads, not this.

`turnService.getWaitingMessages(sessionId)` lists the steering messages
and follow-ups that wait, each with its `content` (`text()` joins its text parts);
`withdrawMessage(sessionId, messageId)` and `withdrawAllMessages(sessionId)` take them back. Withdrawing returns `false` for a
message already taken up or a follow-up that has started.

An agent belongs to its session: a turn names the session and runs as the
session's agent (`sessionService.changeAgent(…)` changes it). What plugins
provide, a host asks the `PluginRegistry` for that it handed to the builder
(`registry(registry)`): `registry.get(X.class)`.

### Images and documents in a turn

A message can carry more than text: the input of a `SessionTurnRequest` (by id, a `TurnRequest`)
is a `List<ContentPart>`, made with `SessionTurnRequest.of(parts)`, and `SessionTurnRequest.text(…)`
is its text-only short form; `withFiles(path…)` adds files beside the text. From
[`ImageDemo`](https://github.com/mindconnect-ai/mindconnect/blob/main/agents/demo/mc-agent-session-demo/src/main/java/ai/mindconnect/demo/session/ImageDemo.java):

```java
ContentPart.Image image = ContentPart.Image.of(Path.of("triangle.png"));   // or Image.of(bytes, "image/png")
Turn turn = session.run(SessionTurnRequest.of(List.of(
        ContentPart.text("What number is written on the triangle?"), image)));
```

The parts are `ContentPart.Text`, `Image`, `Audio` and `Document` (`mc-agent-loop-api`), with
`ContentPart.text(…)` as the short form of a text part. The media parts have `of` factories that
carry the bytes inline: `Image.of(bytes, mediaType)` and `Image.of(path)` (png, jpg, gif, webp),
`Document.of(bytes, mediaType, name)` and `Document.of(path)` (pdf, txt, md, csv, html, json),
`Audio.of(bytes, mediaType)` and `Audio.of(path)` (mp3, wav, m4a, ogg, webm, flac). A part that
lives elsewhere is built with its record constructor and a `MediaSource` — `Url(url)` or
`FileId(id)` of the [file store](./persistence.md):
`new ContentPart.Document(new ContentPart.MediaSource.FileId(id), "offer.pdf")`. Whether a model
reads a part depends on the model; the session keeps every part with the message.

### Listing and forking sessions

A harness that shows its user's earlier sessions, or tries a second approach
from where a session stands, needs no management:

```java
List<Session> mine = sessionService.getSessions(user);                // newest first
SessionHandle fork = session.fork();                                  // a copy that goes its own way
Session child = sessionService.open(SessionSpec.forkOf(session.getSession())
        .childOf(session.getSessionId()));                            // the same, under the session
```

- `getSessions(user)` returns the user's sessions that stand under no other, newest
  first: those opened and their forks, not the sessions of sub-agents nor forks
  taken as children. `SessionSpec.of(agent)` is a session of
  `SessionSpec.LOCAL_USER`, so a program without users lists with that.
- `session.fork()` opens `SessionSpec.forkOf(session.getSession())` and hands out a handle on it,
  held by the runtime like any other: a new session with everything said so far; from then on what is said
  in either is not seen in the other. It has the same user, agent and metadata
  (the working directory, say) and the same parent; the names of the source's
  sub-agent sessions stay behind. A turn of the source that has not ended —
  running, or waiting for an approval or an answer — goes along as far as it got:
  its user's message and the steps it has finished, up to its first tool call
  without a result. It is a closed turn in the fork; it runs on, and asks what
  it asks, only in the source. Steering messages and follow-ups waiting for the
  source stay with it (`ForkDemo`).
- `childOf(session.getSessionId())` makes the same copy with the source as its parent: it is not in
  `getSessions`, and a listener of the source hears it.

With management installed, `SessionManagement.fork` and `forkAsChild` make the
same copy and add what management keeps about a session: the title marked as a
fork, no status taken over from the source, a summary only where the fork has
the messages it sums up, and the user told that a session was opened.

### What a session used, and what it cost

Every message a model call produced carries that call's usage, and the model
that answered: the config the call was routed by and the model the provider was
asked for (`TurnMessage.usage()`, `llmConfigName()`, `modelName()`). A session's
usage is counted from them:

```java
SessionUsage own = sessionService.getUsage(session.getSessionId());                        // the model calls of its own turns
SessionUsage all = sessionService.getUsageIncludingChildSessions(session.getSessionId());  // and those of its sub-agents' sessions
own.total();      // Usage(inputTokens, outputTokens, cachedInputTokens, reasoningTokens)
own.byModel();    // per config, model and UTC day
```

The input and output totals are what the provider bills as input and output:
Anthropic's cache reads and cache writes count as input, Gemini's thinking counts
as output. Inside the totals two shares are kept where the provider reports
them, and are zero otherwise: `cachedInputTokens`, the input read from the
provider's prompt cache (OpenAI's `cached_tokens`, Anthropic's
`cache_read_input_tokens`, Gemini's `cachedContentTokenCount`), and
`reasoningTokens`, the output the model spent thinking (OpenAI's
`reasoning_tokens`, Gemini's `thoughtsTokenCount`; Anthropic counts thinking in
its output without a share of its own). A message stored before the shares were
kept reads them as zero.

`getUsage` counts each round of each turn of the session. A sub-agent runs in a
session of its own, so its calls are in `getUsageIncludingChildSessions`; the
history a fork started with is its source's and is not counted again; what the
runtime asks on its own, such as a session's title, writes no message and is not
counted. A message stored before messages named their model counts with the
model unknown.

The money is not the session's business: prices live with the LLM configs
(`LlmPrice`, per config, model and period). `LlmCostService` (`mc-llm-gateway`)
prices a list of `LlmUsage` over the price and config repositories; for a
session, `SessionUsageMapper.llmUsages(usage)` (`mc-agent-plugin-llm`) makes that
list from `byModel()`:

```java
LlmCostService costs = new LlmCostService(priceRepository, configRepository);
LlmCost cost = costs.cost(SessionUsageMapper.llmUsages(all));
cost.amountByCurrency();   // {USD=0.0123}, unrounded
cost.unpriced();           // the usages no price covers
```

A usage routed through an alias is priced by the config the alias points at
today. Each usage is priced by the period of its config and model that covers
its UTC day, its cached input at the price's cached-input rate where the price
has one and at the input rate otherwise; the sums are per currency. What no
price covers is listed as unpriced: a model without a price on that day, a
usage that does not say its model, an alias whose target is gone.
`costOfEach(usages)` prices each usage on its own, for a table with a row per
model or call. The admin UI shows a session's usage and cost this way, and `mc
session show` prints it at the prices in the home's `llm-prices/`.

### Testing an agent without a model

`mc-agent-loop-scripted-model` ships `ScriptedModel`, a model a test speaks for.
Add it with test scope and hand it to any builder's `modelGateway(...)`:

```java
ScriptedModel model = new ScriptedModel()
        .callTool("look_up_ticket", Map.of("key", "SUP-42"))   // the loop runs the tool and asks again
        .answer("SUP-42 is open.");
try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).tool(lookUpTicket)
        .without(SessionTitleGeneratorPlugin.class).build();
     SessionHandle session = runtime.openSession(SessionSpec.of(agent))) {
    assertThat(session.ask("How is SUP-42?")).isEqualTo("SUP-42 is open.");
}
assertThat(model.requests().get(1).messages().getLast().text()).contains("open");
```

Each call takes the next step of the script: `answer(text)`, `streamAnswer(text)`,
`callTool(name, arguments)`, `fail(TurnFailure.Kind, message)` or `fail(exception)`.
`hold(future)` or `holdFor(duration)` keeps the step after it until the test
releases it; `usage(input, output)` sets what the answers after it report;
`alwaysAnswer(text)` answers every call the script has no step for.
`forAgent(instructionsStart, script)` gives a sub-agent a script of its own, and
`forRequests(predicate, script)` any other calls. `requests()` are the calls the
script answered — instructions, tools and messages for assertions — and
`nextRequest()` waits for the next one, so a test can answer while a call is
under way: a call that finds no step waits up to ten seconds for one. The
runtime's own calls, such as a session's title after its first turn, take steps
too: build the runtime without `SessionTitleGeneratorPlugin`, or route them with
`forRequests(request -> request.turnId().startsWith("session-title"), …)`.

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
| `permissionRule(PermissionRule…)`, `permissionMode(mode)` | whether a tool call runs, asks first or is refused (`PermissionRule.allow/ask/deny(tool)`, see [who may call a tool](#which-calls-ask)); stated the same way as on `AgentLoopBuilder`. `permissionMode(mode)` is the plugin setting `PermissionPlugin.PERMISSION_MODE` (`agent.tools.permission-mode`), which a `setting(…)` or a setting source can give as well |
| `promptRenderer(…)` | how instructions written as templates become what the model reads — `new PebblePromptRenderer()` of `mc-agent-loop-pebble`; without one instructions are read as written |
| `promptVariable(name, value)` | a value the instructions may name, asked whenever they are rendered — the date, the user's name; as on `AgentLoopBuilder` |
| `approvalMemory(…)` | where "allow for this session" is remembered; in memory by default |
| `dataDirectory(Path)` / `store(Plugin…)` | the sessions on files under the directory, or in the stores the plugins provide (`store()` alone: memory); the turns' task queue stays in memory unless a plugin such as `FileTaskQueuePlugin` provides another |
| `setting(Setting, value)` | a plugin's or tool's setting in code, such as `setting(SubAgentPlugin.MAX_DEPTH, 3)` — what an installation sets in its properties (`mindconnect.agent.sub-agents.max-depth`), ahead of every setting source; `null` leaves it to the sources and the default. Many values at once come from a `SettingSource` (`SettingSource.of(map)`) provided in the registry handed to `registry(…)`; `registry.settings()` lists every setting the plugins declared or the tools read (`SettingsDemo`) |
| `plugin(…)` | anything else, see below — one hook without a class of its own with `Plugin.around(point, hook)`, `Plugin.before(…)`, `Plugin.after(…)`, and services without one with `Plugin.of(name, registry -> registry.provide(type, factory))`; also the scope of a host that serves several namespaces (a `ScopeSupplier`), a task queue of its own (a `TaskQueue`), sessions on files or in Postgres (`FileSessionRepositoryPlugin`, `PgSessionRepositoryPlugin`) or in a store of the program's own (see [a store of your own](./persistence.md#a-store-of-your-own)), or the turns' queue on files (`FileTaskQueuePlugin`): each is a service a plugin provides in place of the in-memory default |
| `registry(PluginRegistry)` | the registry the plugins are installed in, for a host that asks it for what the plugins provide; started and closed by the runtime |
| `without(Class)` | leaves a default capability out |

An agent is offered only the tools it names, so a tool handed to `tool(…)` that no agent names would
be left out without a word; the builder logs one warning at the first turn naming such tools
(`UnnamedToolWarning`), with the `withTools(…)` line that fixes it.

The default capabilities, each a plugin: skills, tool search, sub-agents
(`run_agent`, `run_agents`, `list_agents`), permissions and input and output
guards from the session core, `mc-agent-session`, which also gives every template
the plain facts (`agent_name`, `user_id`, `session_id`, `tools`); the date and time
(`DateTimePlugin`), [memory](./memory.md), response reviewers and session
titles from `mc-agent-plugins-standard`. **A plugin of a kind
the builder installs itself takes that one's place**, in the same position —
`.plugin(new SubAgentPlugin())` with its settings configures the sub-agents instead
of adding a second set — and every other plugin comes after the defaults.

## What an installation adds

A runtime that keeps its agents, sessions and LLM configurations, reads the
tools from the classpath and serves several users is the same builder with
more plugins. They live in the session modules (`mc-agent-session-file`, `-pg`, `-llm`,
`-tools`, `-filestore`, `-jtokkit`), in the areas' store modules and in `mc-agent-management`:

| Plugin | Brings |
|---|---|
| `File…`, `Pg…RepositoryPlugin` of each area, `LlmRepositoryPlugin` | the repositories the others ask for, in memory where none is installed — LLM configs and prices, messages, sessions, agents, skills, traces, todo lists, the users' memory, workflows — on files under a data directory, in memory, or in one Postgres database; one plugin per area and place, each from the area's own module |
| `LlmGatewayPlugin`, `ModelGatewayPlugin` | the stored LLM configurations as models: a gateway per provider family behind one chat that routes by the configuration's name, embeddings, transcription, credentials encrypted — and the loop's model port over it with a key, a trace of every provider call — and the runtime's model on top |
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
        .plugin(new LlmRepositoryPlugin())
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

### MCP servers registered once, switched on per user

`McpGatewayPlugin` (`mc-mcp-gateway`) provides the in-process `McpGateway` and its
`McpRegistryAdmin`; the tool registry's MCP provider finds the gateway, so every registered
server's tools are tools of the runtime, named `<prefix>_<tool>`. Registrations are kept in
memory unless `FileMcpStorePlugin` keeps them under `data.base-dir`
(`<data>/<namespace>/system/mcp-servers`, as a server does). Process and docker targets start
only where the program allows them: `McpGatewayPlugin.ALLOW_PROCESS` and `ALLOW_DOCKER`
(stored keys `mcp.allow-process`, `mcp.allow-docker`), off by default. With `UserPlugin`
installed, a user's row `group:mcp/<server>` in `UserToolService` adds that server's tools to the
user's sessions without the agent naming them, and switching the row off takes them out again.
The row names that server's tools whether one server is registered or several, and a server
saved after the runtime is built is a tool of it from the next lookup on.
`UserMcpDemo` in `agents/demo/mc-agent-mcp-demo` shows it, with a small MCP server of its own.

### One installation in a builder

`ManagementRuntimeBuilder` (`mc-agent-management-builder`) is that installation on files, ready
made: sessions, stored agents, stored skills, users, namespaces and each user's own tools under one
data directory, `ManagementPlugin` over them, the tool registry with the tools of the class path and
the built-in tools working in each session's working directory. It builds a
`ManagementRuntime` (`mc-agent-management-api`), which stands on its own: `in(scope)`, the runtime
seen from one namespace and user, is the way to everything kept per namespace; `current()` is the same
view following the scope the calling thread carries at each call; beside them are only the
installation-wide `userService()`, `userToolService()` (any user's own tools, by user id) and
`namespaceService()`, `runIn(scope, body)` for the special cases, `get(type)` and `close()`.
`in(scope)` hands out a `ScopedManagement` with `agentManagement()`, `sessionManagement()`,
`ownToolService()` (the scope user's own tools), `openSession(spec)`, `openSession(agentName)`,
`findSession(sessionId)` and `listen(sessionListener)`. A user's sessions are listed with
`sessionManagement().getSessions(user)`; `sessionManagement().listen(user, listener)` tells what
changes about a user's sessions, in every namespace ([Listening](#listening)); `listen(sessionListener)`
on the view hears every session of the scope's user in its namespace — what changes about them and
every turn's events, pieces, waits and end — the ones opened after it included, until the
subscription or the runtime is closed.

Code without a request of its own — a library, a job, a demo — names its scope with `in(scope)`.
Code whose thread already carries the scope — a web request the server's filter bound — uses
`current()`: its services read the thread's scope, and what it opens, finds or listens to is in the
scope the thread carries at that call; a handle it hands out keeps that scope. On a runtime fixed to
one scope, `current()` is that scope. A host that works on sessions and turns as such gets
`SessionService` and `TurnService` with `runtime.get(...)`; they work in the calling thread's scope.

`openSession(spec)` opens the session through the session management, as `sessionManagement().open(spec)`
does — the directory policy, the default working directory and type, and the mark of a stored agent
apply — and hands out a `ManagedSessionHandle`: a `SessionHandle` that keeps the namespace and
the user it was opened in and does everything there — `ask`, `run`, `submit`, `getMessages`, `listen`,
and what the management does to a session: `fork()` (a handle on the copy), `rename(title)`,
`useAgent(agentName)`, `attachFile(attachment)`, `detachFile(fileName)`, `delete()`. Whoever holds
it needs no `runIn`.
`openSession(agentName)` opens the scope user's session on the stored agent of that name.
`findSession(sessionId)` is the handle on a session of the namespace that exists. Closing the
runtime closes every handle it handed out.

A session on a stored agent is opened through the management, with the same `SessionSpec` the
session runtime takes, made by the management from the agent's id:
`sessionManagement().open(sessionManagement().specOn(user, agent.id()).inDirectory(project))`; one on a
definition of its own is `sessionManagement().open(SessionSpec.of(user, definition))`. There is no
spec without an agent. The spec
also says `childOf(parent)`, `withAdditionalDirectories(…)` and `withMetadata(ManagedSession.TYPE,
…)`; each directory passes the installation's `SessionDirectoryPolicy`. A turn in such a session is
started like any other, with the `TurnService`, and
runs on the definition the session keeps.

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

The plugins, in the one order the server installs them too — the Spring starter builds its runtime
with this builder: `MigrationPlugin`, `LlmCallTracePlugin`, `ToolRegistryPlugin`, the directory
plugins switched on (below), `ManagementPlugin`, `AttachmentPlugin`, `ToolResultPlugin`,
`TodoPlugin`, `UserMemoryPlugin`, the stores on files (sessions, the turns' task queue
`FileTaskQueuePlugin`, agents, skills, traces, todo lists, user memories, tool settings, the
migration log), `NamespacePlugin` with `FileNamespacePlugin`,
`UserPlugin` with `FileUserPlugin`, then the program's own `plugin(…)`. Deleting a namespace removes
its folder below the data directory, as on a server. The data of each namespace is migrated to the
library's version the first time the namespace is bound after the build (`migrations.enabled`).

A host with more to install says so: `registry(registry)` hands in a registry of its own, and what it
installed into it first comes before the installation's plugins (the server: its services, the LLM
gateway, the workflows, the uploads); `scope(scopeSupplier)` replaces the calling thread's scope
(a strict one, or one fixed namespace); `store(plugin…)` puts other stores where the files would be
(the server's Postgres stores; none: memory, the task queue too); `without(type)` leaves one of the
installation's plugins out for a host that installs it itself — the server leaves out
`FileTaskQueuePlugin` and keeps its own queue (`mindconnect.task-queue.*`); `userHomes()` is a server's directories — a home per
user below the data directory, sessions within it, the instruction files, skill files and a
project's agents read where the settings say — with the registry's tools alone.

Beside these it takes the session builder's `model(…)`, `chatGateway(…)`, `defaultModel(…)`,
`modelGateway(…)`, `agent(…)`, `skill(…)`, `permissionRule(…)`, `permissionMode(…)`,
`approvalMemory(…)`, `inputGuard(…)`, `outputGuard(…)`, `promptRenderer(…)`, `promptVariable(…)` and
`setting(…)`, with the same meaning. It leaves out what an installation does another way: the tools are
the registry's (`tool(…)`, below), so there is no `toolResolver(…)`, `tools(…)` or
`mcpServer(…)`; directories of skills and agents are `skillFiles(…)` and `userAgents(…)`, so there is
no `skillDirectory(…)` or `agentDirectory(…)`; and skills or agents from elsewhere come from a
`plugin(…)` that contributes a `SessionSkillResolver` or `SessionAgentResolver`, not from
`skillResolver(…)` or `agentResolver(…)`.

`tool(Tool…)` puts a tool of the program's own into the tool registry, without `META-INF/services`: as with the session builder's `tool(…)`, an agent that names it is offered it, and beyond that a user can switch it on in `ownToolService()` (or `userToolService()` on the runtime) and the operator's tool settings and permission rules apply; a name a tool of the class path has already fails `build()`. An agent naming a registry tool is what offers it; whether a call runs, asks or is refused is decided as for any other tool ([which calls ask](#which-calls-ask)) — the registry states no permission rule of its own, so `permissionRule(…)`, the settings files and `permissionMode(…)` (in the Spring starter `mindconnect.agent.tools.permission-mode`) hold for a registry tool as for any other.

On its own files the installation goes on in the next runtime over the same data directory — the
next process of a command-line tool that runs one command per process: the sessions and their
messages are there, and so is a turn waiting for an approval or an answer, which
`TurnService.getOpenInterruptions(sessionId)` lists and `TurnService.submitResume(sessionId, answers)` answers; the turns of a
session keep their order. A turn that was running when the process died is not: the next runtime
fails it when its queue starts, and the session goes on with the next turn. One that was running
when the runtime was closed is handed back and runs again from its start in the next runtime. A
finished turn stays in the queue for an hour, so that whoever started it can read how it ended
(`TurnService.findTurn`), and is removed after that — `findTurn` then returns nothing; its messages stay
with the session (`task-queue.retention`, an hour unless set; see
[What is kept and what is cleaned up](./retention.md)). An approval's time limit
(`agent.approval.time-limit`, 10 minutes) is a task in the queue as well and holds across processes;
a long one keeps that task on disk until it is due.
The data directory is one process's at a time: the task queue's `task-queue/*/.lock` is released
by `close()`, the namespace folders' `.mc-partition.lock` only when the process ends.

A process that only reads — a command that lists sessions, shows a turn or the questions that
wait — says `setting(TaskQueuePlugin.RUN_WORKERS, false)` (`task-queue.run-workers`, on by
default) on the session or management builder. Its queue then has no workers: it takes up no turn
that waits in the queue or was handed back, so nothing runs and nothing is cut off again at
`close()`. Reading sessions, turns, messages and open interruptions works as always. What would
run does not: a turn submitted, an answer to an interruption, background work and the time limit
of an approval are only queued, and run in the next runtime with workers over the same data
directory. A turn that crashed while running is still failed when such a queue starts.

One runtime serves many namespaces. Sessions, agents, skills and the operator's tool settings are
kept per namespace: `runtime.in(Scope.of(namespace, user))` is the runtime seen from that scope, and
everything got or done through it works there, on any thread. The handles it opens are the runtime's
and close with it. A program with one namespace takes `runtime.in(Scope.local())`, the namespace
`local` on nobody's behalf, or the scope it gave the builder. `runIn(scope, body)` binds a scope to the
calling thread for a body that needs it bound — the session runtime underneath, say. Users, their own
tools and the namespaces are kept for the whole installation, under `<data>/system`.

```java
try (ManagementRuntime runtime = new ManagementRuntimeBuilder().model(config).dataDirectory(data).build()) {
    Scope anna = Scope.of(new Namespace("acme"), UserId.of("anna"));
    runtime.in(anna).ownToolService().add(NewUserTool.of("order_status"));
    ManagedSessionHandle session = runtime.in(anna).openSession(SessionSpec.of(assistant));
    // The handle stays in acme, on anna's behalf.
    String answer = session.ask("What is the status of order A-1002?");
}
```

A tool a user switches on must be in the tool registry: a `ToolFactory` or `MultiToolProvider` on
the class path (`META-INF/services`), or an MCP server's. `UserToolDemo` and `NamespaceDemo` in
`agents/demo/mc-agent-management-demo` show both halves. The files around a
session are read only where the program says so: `instructionFiles(userDirectory)` (`AGENTS.md`),
`skillFiles(userDirectory)` (the user's and the project's `.mindconnect/skills`), `projectAgents()`
(`.mindconnect/agents`), `userAgents(directory)` (the user's agents, same format; a project's agent
of the same name wins), `settingsFiles(userDirectory)` (permission rules and model settings, below).
`home(Path)` does all five and `dataDirectory(home/data)` at once, laid out as
`DirectorySessionRuntimeBuilder` lays out its home (`SettingsFilePlugin.DEFAULT_HOME`, `~/.mindconnect`).

The directory adapters these switches turn on live on the session level, in
`mc-agent-session-directory`: `DirectoryPromptPlugin`, `SkillFilePlugin`, `ProjectAgentPlugin`,
`UserAgentPlugin`, `SettingsFilePlugin`. `SkillSourcePlugin` (management) puts the stored skills
below the files: project over user over stored.

### One person on one machine, without management

`DirectorySessionRuntimeBuilder` (`mc-agent-session-directory-builder`) builds a `SessionRuntime` with everything under one
home (`~/.mindconnect` unless `home(path)` says otherwise) — `AGENTS.md`, `skills/`, `agents/`,
`settings.json`, the sessions on files in `data/` — every file of the working directory read, the
built-in tools working there, for `SessionSpec.LOCAL_USER`. There are no stored agents: agents come
from code (`agent(…)`), the project and the home.

```java
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().model(config).agent(coder).build();
     SessionHandle session = runtime.openSession(SessionSpec.of(coder).inDirectory(project))) {
    System.out.println(session.ask("Fix the failing test."));
}
```

`ParallelSessionsDemo` and `ProjectDirectoryDemo` in `agents/demo/mc-agent-directory-demo` show both.

#### A harness of one's own

A department that ships its own harness adds its parts on top, with the names and meaning of
`SessionRuntimeBuilder`: `agent(…)`, `tool(Tool…)`, `toolResolver(…)`, `skill(SkillDefinition…)`,
`skillDirectory(Path)`, `agentDirectory(Path)`, `plugin(Plugin…)`, `without(Class)`,
`setting(setting, value)`, `inputGuard(…)`, `outputGuard(…)`, `permissionRule(…)`,
`permissionMode(mode)`, `promptRenderer(…)`, `promptVariable(…)`. How they combine with what the
builder installs:

- **A tool** comes beside the built-in tools and wins a name it shares with one of them.
- **A skill** given in code comes beside the skills of the home and the project and wins a name it
  shares with one of theirs.
- **A plugin** is installed after the plugins of the home: a service it provides, such as a
  `SessionRepository`, replaces theirs (sessions are then not on files); agents or skills it
  contributes come below those of the files; what its `after` hook on `SessionHook.INSTRUCTIONS`
  adds stands ahead of the user's and the project's `AGENTS.md`. Such a hook is how house
  instructions reach every agent, the user's own included.
- **A setting** that says where the home's files are (the data directory, the user's instructions,
  skills, agents, settings) is refused: those follow `home(path)`.
- **`permissionMode(mode)`** holds for a tool neither the settings files nor `permissionRule(…)` decide.
- **A rule given in code** is weighed with the settings files' rules, the strongest holding: a
  `deny` or an `ask` given here holds against a file's `allow`.

There is no `mcpServer(…)`: the MCP client is a foreign library `mc-agent-session-directory-builder` does not bring. Nor
is there `tools(…)` (every built-in tool is on), `approvalMemory(…)` ("allow for this session" is kept with the session), `skillResolver(…)`, `agentResolver(…)` or `registry(…)`. A program that needs
one of those puts its runtime together with `SessionRuntimeBuilder`.

**MCP servers** come in through `toolResolver(…)`: add `mc-agent-tools-mcp` and hand over the
resolver `mcpServer(…)` would have made. The runtime closes it, and with it the connections; an
agent is offered the server's tools its definition names, and each asks first unless a rule allows it:

```java
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
        .model(config)
        .toolResolver(McpToolResolver.of(
                McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem", project.toString()),
                McpServer.http("docs", "https://mcp.example.com/mcp").withHeader("Authorization", "Bearer " + token)))
        .permissionRule(PermissionRule.allow("fs_read_text_file"))
        .build()) {
    …
}
```

`DirectoryBuilderMcpTest` in `agents/demo/mc-agent-mcp-demo` runs this with a stdio server of its own
and a scripted model.

```java
AgentDefinition companyCoder = AgentDefinition.of("company-coder", "gpt-6-luna")
        .withDescription("The company's coding agent.")
        .withInstructions("""
                You are the coding agent of ACME. House rules: look up every ticket a request names before
                you answer, never guess its state, and load a skill before doing what it is for.""")
        .withTools("look_up_ticket", "bash", "file_read", "file_list", "grep");

Path workingDirectory = Files.createTempDirectory("project");
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .home(Files.createTempDirectory("home"))
        .agent(companyCoder)
        // Beside the built-in tools.
        .tool(MethodTool.of(new TicketTracker()::lookUpTicket))
        .skill(SkillDefinition.of("customer-reply", "How we answer a customer about a ticket.", """
                Two sentences: the state of the ticket in plain words, then when the customer can expect
                the fix. Name the ticket key. No internal details."""))
        // Not offered at all: the harness runs no shell commands.
        .permissionRule(PermissionRule.deny("bash"))
        .plugin(Plugin.before(SessionHook.TOOL_CALL, invocation -> {
            System.out.printf("[audit] %s called %s with %s%n", invocation.context().session().userId().value(),
                    invocation.call().toolName(), invocation.call().arguments());
            return BeforeOutcome.proceed(invocation);
        }))
        .build();
     SessionHandle session = runtime.openSession(SessionSpec.of(companyCoder).inDirectory(workingDirectory))) {
    String question = "A customer asks about SUP-42. What do I tell them?";
    System.out.println("> " + question);
    System.out.println(session.ask(question));
}
```

`CompanyHarnessDemo` in `agents/demo/mc-agent-directory-demo` is this `main` in full.

#### Settings files

With `SettingsFilePlugin` — `settingsFiles(userDirectory)` of `ManagementRuntimeBuilder`, always on
in `DirectorySessionRuntimeBuilder` and in the command-line tool `mc` (`mc-agent-command-app`) — two
`settings.json` files hold for a session: the user's `<home>/settings.json` and the project's
`<working directory>/.mindconnect/settings.json`. Every field is optional; a missing or empty file
says nothing, a malformed one or a field of the wrong type is an error naming the file and the
field. Read on every tool call, so an edit holds from the next one.

```json
{
  "model": "research-model",
  "temperature": 0.2,
  "maxOutputTokens": 4000,
  "reasoningEffort": "low",
  "permissions": {
    "allow": ["file_read", "grep"],
    "ask":   ["bash", "file_write"],
    "deny":  ["file_edit"]
  },
  "projects": {
    "/home/ada/src/shop": {"permissions": {"allow": ["bash"]}}
  }
}
```

- **The project's file may only narrow.** Its `permissions.ask` and `permissions.deny` apply (a
  `permissions.askEveryTime` list of a file from before @mc.version@ is read as `ask`); its `permissions.allow` and its model fields are ignored: a cloned
  repository must not be able to allow a tool or choose a model.
- The files' rules are weighed with every other rule, those given in code (`permissionRule(…)`)
  included: the strongest that covers a tool holds ([which calls ask](#which-calls-ask)). A file's
  `allow` therefore does not loosen a `deny` or an `ask` given in code.
- **"Allow for this session"** is kept with the session, as everywhere; it writes nothing into a file.
  Who wants a tool allowed for good in a project writes an `allow` rule into the user's file, under
  `projects` and the absolute working directory (`"projects": {"<dir>": {"permissions": {"allow": ["bash"]}}}`).
- **The model fields** of the user's file are the user's default, below the session's and the
  agent's. `DirectorySessionRuntimeBuilder.build()` refuses a `model` that none of the configs given to
  `model(LlmConfig...)` is called, naming the file.

The user's agents in `<home>/agents/<name>.md` (the format of a project's `.mindconnect/agents`) are
offered to every agent as sub-agents, their tools cut from the caller's; `mc session open --agent NAME`
finds them too, after the project's agent of that name.

## Who may call a tool {#which-calls-ask}

In short: a tool that changes something — `bash`, `file_write`, `file_edit`, `mail_send` — and
every MCP tool ask before they run; reading tools run. The same decision holds for a bare loop, a
session, an installation and the Spring starter.

**The words.** A *tool* has one name, its tool name (`bash`). A *binding* offers it to an agent,
under that name or under a name of its own (`ToolBinding.of("my_shell").forTool("bash")`); the
model calls the *offered name*, and every call carries the tool it stands for (`ToolCall.tool()`).
A *rule* (`PermissionRule`) names a tool, never an offered name: `deny("bash")` covers `my_shell`
too, and a rule naming an alias covers nothing. A rule has one of three effects, `allow`, `ask` or
`deny`. The *permission mode* says what holds where no rule decides: `DEFAULT`, `ALLOW`, `ASK` or
`DENY` (`permissionMode(…)` on every builder, the setting `agent.tools.permission-mode`, in the
Spring starter `mindconnect.agent.tools.permission-mode`; `agent.tools.unruled` is still read).
An *approval* is a person's answer to one call: `approve`, `approveForSession` or `reject(note)`.
Given in a session (`resume`, `submitResume`), `approveForSession` also approves the other calls of
the same tool that wait in the same turn, where an approval for the session counts.

**The decision**, from the strongest down — the first line that applies holds:

| | When | The call |
| --- | --- | --- |
| 1 | a `deny` rule covers the tool | is not offered; a call of it is refused |
| 2 | an `ask` rule covers the tool | asks at every call; no remembered approval counts |
| 3 | the mode is `DENY` and no `allow` rule covers the tool | is not offered |
| 4 | the binding says `needsApproval` (the agent's, or the user's own tool) | asks, unless the tool was approved for the session |
| 5 | an `allow` rule covers the tool | runs |
| 6 | the mode is `ALLOW` / `ASK` / `DEFAULT` | runs / asks as in 4 / asks as in 4 if the tool says it changes things (`Tool.needsApproval()`), else runs |

Rules come from every source at once — `permissionRule(…)`, the settings files, a plugin's
`PermissionRuleSource` — and their order does not matter: `permissionRule(allow("*"), deny("bash"))`
denies `bash`. A binding raises approval but never lowers it and never lets a denied tool through.
The narrowest way to let a changing tool run is a rule for it, `permissionRule(PermissionRule.allow("bash"))`;
`permissionMode(PermissionMode.ALLOW)` lets every tool no rule covers run unasked. Which built-in
tools say they change things is listed on [built-in tools](./built-in-tools.md).

**When it is decided.** Once when the tools are offered — the runtime takes that step itself after
every plugin's offer hook, so no plugin can bring a denied tool back — and again when a tool is
called, which is where a rule about arguments will apply.

**What is remembered.** "Allow for this session" (`approveForSession`) remembers the tool, not the
name it was called by, for the rest of the session; it is offered only where a remembered approval
counts (lines 4 and 6). A `reject` answers this one call: the same call — the same tool with the
same arguments — is refused again in the same turn without a new question. Who wants a tool allowed
for good writes an `allow` rule. The chat's card says the same: *Reject*, *Allow once*, and *Allow for
this session* only where it counts; it shows the arguments the tool runs with, the binding's fixed
parameters in (`Interruption.runsWith()`, `approvableForSession()`).

Where nobody can answer, an ask does not hang: a bare loop's turn comes back `INTERRUPTED` and the
caller answers with `resume`; a session's approval is rejected after `agent.approval.time-limit`
(10 minutes; `0s` rejects at once — how a program without a user says that nobody will answer).

## Tools that need an approval

A tool call that has to ask first — a tool that changes things and no rule allows, a binding
marked `needsApproval`, an `ASK` rule — does not end the turn. The turn waits, nothing holds a thread, and
`run` returns it with what it asks:

```java
Turn turn = session.run(SessionTurnRequest.text("Restart billing."));
while (turn.waitsForAnswer()) {
    List<InterruptionAnswer> answers = new ArrayList<>();
    for (Interruption open : turn.interruptions()) {
        String tool = open.toolApproval().orElseThrow().toolName();   // open.question() for what an agent asks the user
        answers.add(askUser(tool, open.runsWith())               // the arguments with the binding's fixed ones in
                ? InterruptionAnswer.approve(open.id())          // approveForSession: for the rest of the session
                : InterruptionAnswer.reject(open.id(), "not now"));
    }
    turn = session.resume(answers);
}
```

`session.resume(answers)` (by id `turnService.resume(turnId, answers)`) answers the turn's own questions and those of a sub-agent it waits
for; interruptions left unanswered stay open, and the turn comes back with them. An answer is made
with `approve`, `approveForSession`, `reject` and `text` and read with `approved()`, `remember()` and
`text()`. It names its call and answers what that call asked last — a call that asks for approval and
then asks the user is answered twice under the same id — and it has the kind of its question:
`approve`, `approveForSession` and `reject` answer an approval, `text` every other question. An
interruption reads with `toolApproval()` (the call) and `question()` (what the agent asks the user).

The first answer to a question counts, whoever gives it. An answer that comes later — after somebody
else's or the time limit's — is not delivered, and neither is one of the wrong kind; the question of
a wrong answer stays open. `resume` passes over such an answer; `submitResume(turnId, answers)`, the
same without waiting, says what arrived in an `AnswerDelivery`: `turns()`, the turns that took an
answer and go on, and `notDelivered()`, those of your answers that were not delivered, each with its
reason: `NOT_WAITING` when nothing open asks under its id any more, `WRONG_KIND` when the question is
open but of the other kind. An answer to a
call the turn never had is an `IllegalArgumentException`, and nothing is delivered.

Whoever holds the session rather than the turn — a controller, a later process — answers by session:
`getOpenInterruptions(sessionId)` lists what waits in the whole session tree, each once, and
`submitResume(sessionId, answers)` finds the call each answer is for anywhere in it — in the session's
own turn, in a sub-agent's it waits for, or in a sub-agent's in the background. Here an answer to a
call nothing waits for is not delivered, and no exception.

An answer takes no listener: the turn exists, so whoever wants to hear how it goes on listens
first — `turnService.listen(turnId, listener)`, or to the session — and answers then; the listener
given with `submit` is still in place.

What a call asks is a message of the session that asked — type `INTERRUPTION`, with the call, the kind
and the details in its metadata — and the answer is written onto that message. A question is open
while it has no answer and its call still waits, so a restart finds it where it was. The call that
asks waits by itself: the calls beside it run on, and each writes its result into the session the
moment it ends. `getMessages` holds the questions; no model is sent one, nor the dispatch markers
(`TurnHistory.asModelReadsIt`). The answered question is told again as a `message` event under the same
id: a message told again replaces the one told before. A bare loop keeps the same message in its
`TurnJournal`: `loop.resume(turn, answers)` writes the answer onto it — and refuses, with an
`IllegalArgumentException`, one that comes late or is of the wrong kind —, and any loop over that
journal, one made anew after a restart too, goes on from there.

Who runs the calls of a turn is an `AgentRoundToolExecutor`. It keeps nothing of a call: it is handed
the call with its state (`ToolCallState`, read from the messages by `TurnHistory.stateOf`) and tells a
`ToolCallListener` what the call asks or ends with, which writes the question or the result into the
journal. That the first answer counts rests on changing a stored message in one step: a `TurnJournal` of
your own does it in `updateMessageMetadata`, a session store in the message repository's `update`
([a store of your own](./persistence.md#a-store-of-your-own)).

An answered turn goes on where it stood — until it completes or asks again — so the
question may be answered from anywhere, much later. A question a sub-agent
raises reaches the turn you ran. A listener is told the moment a call asks: an
`approval_requested` event for that call, once, then `waiting(turn)` once the turn stands still —
nothing of it works any more, so a turn two calls of which ask side by side tells it once, with
both — and `waiting(turn)` again when it stands still anew after an answer let it work on.

A session's listener is told `waiting(turn)` for every turn of its tree — a
sub-agent's too, also one that runs in the background and belongs to no turn you
ran. The turn carries what the answer needs, so a program answers without
searching: `turnService.submitResume(turn.id(), …)` for a turn without a parent
(`turn.parentId()`); a sub-agent's turn under another is answered through that
one, which is told to wait as well. `BackgroundApprovalDemo` shows it, and
[Listening](#listening) says who is told what.

An interruption has one id, `Interruption.id()` — the id of the call that waits — which an answer
names (`InterruptionAnswer.interruptionId()`) and the events carry as `interruptionId()`. On the
wire and in the stored events it goes out as `callId`; an event an older version stored under
`requestId` reads back as well.

When the answer reaches the turn, `approval_resolved` says how: `APPROVED`,
`REJECTED` or `TIMED_OUT`. An approval nobody answers is rejected after
`PermissionPlugin.APPROVAL_TIME_LIMIT` (`agent.approval.time-limit`, 10
minutes by default; `0s` rejects at once, for a program without a user) —
the model reads that nobody answered within the limit. The time limit's answer is no
refusal by a person: the same call, made again in the turn, asks again.

A question that is no approval has no event of its own for its answer: the question told again
as a `message` with its answer says it, for every kind. A client that draws questions reads them
there: `TurnEventViewMapper` (`mc-agent-session-view`) makes `InterruptionRequested` of a question
told as it is asked and `InterruptionResolved` — `APPROVED`, `REJECTED`, `TIMED_OUT`, or `ANSWERED`
for a reply in words — of one told with its answer, which the REST API sends as
`interruption_requested` and `interruption_resolved` and answers under
[`…/interruptions`](./rest-api.md#interruptions). A listener that wants these views of a turn extends
`TurnViewListener` from the same module and is handed each of them.

### Waiting until the work is done

A program whose sub-agents work in the background waits for the whole session tree instead of polling:

```java
SessionStatus status;
while ((status = turnService.awaitIdle(sessionId, Duration.ofMinutes(5))).needsAnswer()) {
    turnService.submitResume(sessionId, turnService.getOpenInterruptions(sessionId).stream()
            .map(open -> open.toolApproval().isPresent() ? InterruptionAnswer.approve(open.id())
                    : InterruptionAnswer.text(open.id(), "Decide for yourself.")).toList());
}
// IDLE: everything is done — BUSY: the time limit passed first
```

`awaitIdle(sessionId, timeout)` waits for the session and every session beneath
it: it returns `IDLE` once no turn runs or stands in line, no message waits, and no sub-agent in the
background still works or has its answer on the way to the session; `NEEDS_APPROVAL` or
`NEEDS_INPUT` once nothing in the tree works any more and something in it asks, so that
`getOpenInterruptions` lists all it asks then; `BUSY`
when the time limit passed first. `getSessionStatus(sessionId)` says the same without waiting,
`awaitIdle(sessionId)` waits without a time limit; a `SessionListener` is told each change
instead ([the status and its rule](#what-changes-about-a-session)).

One turn is waited for with `turnService.awaitStandstill(turnId)`, which is what `run` and
`resume` do: it returns the turn once it has ended or stands still for an answer — nothing of it
works any more — at once for a turn that stands so already, and with a timeout — `awaitStandstill(turnId, timeout)` — the turn as it runs
when the time limit passed first (`turn.standsStill()` tells the two apart). Both waits ask how
the turns stand, not what they say, so they need no listener and hold on every node of a shared
task queue: a stop made by another process is found within two seconds.
Whether a single turn stands still until someone answers is `turn.waitsForAnswer()` (the loop's
`TurnOutcome.waitsForAnswer()` on its level). Loop and session use the same two words: `WAITING`
for a turn that waits for its tools, `INTERRUPTED` for one that waits for an answer. A session's
turn reads `INTERRUPTED` once nothing of it works any more and a call of it asks; while one call asks
and another still runs it reads `WAITING` and lists the question already.
The wait is woken by the task queue's transitions in this process; where several processes share a
queue (Postgres), it also looks again every two seconds for work that ended elsewhere.

### Listening

Who listens decides what is heard:

| Who listens | With | Hears |
|---|---|---|
| one turn: `turnService.submit(request, listener)`, and for a turn that exists `turnService.listen(turnId, listener)` | `TurnListener` | that turn and the turns under it — the sub-agents it called and waits for, which `ofSubAgent()` marks — to its end, through every wait for an answer; `waiting` and `ended` for that turn alone. Nothing of another turn of the session; of a sub-agent in the background only `sub_agent_started` and `sub_agent_done` |
| one session: `session.listen(listener)` on a `SessionHandle`, until the handle is closed; by id `sessionService.listen(sessionId, listener)` | `SessionListener` | every turn of the session and of every session beneath it — its sub-agents' and its forks taken as children — and what changes about those sessions; `waiting(turn)` and `ended(turn)` for every turn of the tree, also a sub-agent's in the background, which no turn of the session waits for |
| all sessions of a user: `sessionManagement.listen(userId, listener)` | `SessionLifecycleListener` | what changes about the user's sessions that stand under no other; never what a turn says |
| all sessions of the scope's user in its namespace: `ScopedManagement.listen(listener)`, until the returned `Subscription` or the runtime is closed | `SessionListener` | what changes about those sessions and every turn of each one's tree — events, pieces, waits and end — the sessions opened after the call included |

```java
public interface TurnListener {
    void event(TurnEvent event);             // a whole step: a tool call, its result, a question, a message, the end
    default void listening(TurnId turnId, Subscription place) { }  // told first: the turn heard, and the place to close early
    default void delta(TurnDelta delta) { }  // a piece of a message while the model writes it
    default void waiting(Turn turn) { }      // a turn stands still for an answer; again when it stands still anew
    default void ended(Turn turn) { }        // a turn is over: completed, failed or cancelled; once per turn
}
public interface SessionLifecycleListener { void session(SessionLifecycleEvent event); }  // opened, renamed, …
public interface SessionListener extends TurnListener, SessionLifecycleListener { }
```

What a listener relies on:

- **A thread of its own.** A listener is told on a thread of its own, in the order things happen.
  `run` does not wait for a session listener and may return before it has heard the turn's last
  events; a program that reads a turn's stream and then its end gets both in order from the
  listener of `submit`. A listener that throws loses that call and costs the turn nothing.
- **Stops come last, and carry the turn.** Every event and piece up to a stop has reached the
  listener before `waiting` or `ended` for that stop. Both carry the turn as the stop told it — a
  waiting turn with what it asks in `interruptions()` — so the queue forgetting a finished turn
  under its retention does not matter to them. `ended` is told once per turn.
- **Standstill.** A turn stands still when nothing of it works any more: it has ended, or every
  call of it — and of the sub-agent turns it waits for — has ended or asks. One call that asks
  while another still runs is no standstill: the question is told as its event at once, and
  `waiting` follows with all the turn asks. A session listener is then told `waiting` for the
  sub-agent's turn and for every turn above it; the one to answer is the turn without a parent
  (`turn.parentId()`). A sub-agent in the background that asks is no standstill of the turn that
  started it, which runs on: only the session's listener is told, for the sub-agent's turn.
- **From now on.** `listen` hears until its `Subscription` is closed, or the runtime is. Nothing is
  replayed, and nothing happens in a session before its first turn: whoever listens right after `open`
  hears all of it. A client that opens while a turn runs asks `turnService.findUnfinishedTurn(sessionId)`
  (over REST a session's `turnId` and `turnStatus`) and listens to the session.
- **With what sets the turn going.** A turn's listener is given with `submit`, or put on a
  turn that exists with `turnService.listen` before it is answered, and is in place before the turn
  runs or goes on, so it misses nothing and hears nothing said before. It is told first, on the caller's
  thread, which turn it hears and its place (`listening(turnId, place)`), and is let go at the
  turn's end; a host that streams a turn to its first standstill closes the place in `waiting` or
  `ended`, which come after everything the turn said up to there, and one whose client left closes
  it then. Whoever does not listen passes `TurnListener.NOBODY`. A message a guard refuses is
  thrown by `submit` itself, and no listener stays behind.
- **One process.** Listeners are told inside the process that runs the turn. With a task queue
  shared by several nodes, a listener on another node hears nothing, a turn's `waiting` and
  `ended` included; how a turn stands is right on every node (`findUnfinishedTurn`, `findTurn`), and so
  are the waits for it ([Waiting until the work is done](#waiting-until-the-work-is-done)).

#### What a turn tells

A `TurnEvent` is a whole step: a `kind`, the session and the turn it is from, the turn that started
that one (`parentTurnId`, set for what a sub-agent does), and `details` — plain values, so the
event is the same in a buffer and on the wire. `event.event()` gives the runtime's own kinds in
their typed form: what the loop reports (`TurnStreamEvent`, and as a `TurnInterruptionEvent` a
question one of its calls asks) and what the runtime adds about the turn as a whole
(`SessionStreamEvent`). Each of the two is sealed; they share no sealed root, so a `switch` over
`event.event()` needs a `default`.

| Kind | Tells |
|------|-------|
| `asking_llm` | the model is asked — before every call of the model |
| `tool_call_started`, `tool_call_result`, `tool_call_failed` | a tool call and how it came out |
| `approval_requested`, `input_requested` | a call asks — for an approval, or anything else — told the moment it asks, also while other calls run |
| `approval_resolved` | an approval has its answer — approved, rejected, or timed out |
| `waiting` | the turn stands still for an answer; told again when it stands still anew after one |
| `resumed` | something the turn waited for has been answered, told for each answer; other questions may still be open |
| `steered` | a steering message entered the turn |
| `turn_usage` | what the turn has cost |
| `done`, `error`, `cancelled` | the turn came to its end, failed (with its `TurnFailure`), or was cancelled; an event kept as `error` with the status `CANCELLED` (before `cancelled` existed) still reads as `Cancelled` |
| `sub_agent_started`, `sub_agent_done` | a turn another turn started — or a sub-agent another turn started in the background — begins (with the agent's `origin` — `this project`, `the user's home` — where it has one) and ends, with its answer under `text`; `parentTurnId` is the calling turn |
| `message` | a whole message is in the conversation |

A `TurnDelta` is a piece of a message while the model writes it: its `kind()` is `TEXT` (the
answer) or `THINKING` (the model's readable reasoning), `text()` the piece. A listener that does
not show a message as it grows leaves `delta` alone and misses nothing: the whole message comes as
the `message` event, a turn's answer with `ended(turn)`.

A plugin tells of something of its own with an event of its own kind, through
`SessionEventPublisher` — `review.started`, `skill.loaded` (a skill and where it was found). It
comes out of `event()` as `SessionStreamEvent.Other` and is read with the plugin's `EventType`:
`event.as(SkillPlugin.SKILL_LOADED)`.

#### What changes about a session

A `SessionLifecycleEvent` is one of `Opened` (with the `Session`; a session's
listener hears it for the sessions opened beneath it), `Renamed` (a title was found or given),
`StatusChanged` and `Deleted`. The status is one
`SessionStatus` for a session and every session beneath it, by one rule in this order:

| Status | When |
|---|---|
| `NEEDS_APPROVAL` | a tool call somewhere in the tree waits for an approval |
| `NEEDS_INPUT` | else something in the tree waits for another answer |
| `BUSY` | else something works: a turn runs, waits for its tools or stands in line, a message waits to be taken up, a sub-agent in the background works or its answer is on its way |
| `IDLE` | else |

A question outweighs work: it shows the moment it is asked, also while other calls or sub-agents
still work, and once it is answered and something still works the status is `BUSY` again. A turn
still goes on only once nothing of it works; `awaitIdle` waits for that. `needsAnswer()` is true for `NEEDS_APPROVAL` and `NEEDS_INPUT`.
`StatusChanged` names the session at the top of the tree and is told only when the status differs
from the one told last; `turnService.getSessionStatus(sessionId)` reads it at any time.

A list of sessions follows no turn. The management keeps each session's status with the session
(`ManagedSession.status()`, read with `SessionManagement.getSessions`, `getSession`, and `findSession`
where the session may not be there) and tells what changes
about a user's sessions:

```java
registry.get(SessionManagement.class).listen(userId, event -> {
    switch (event) {
        case SessionLifecycleEvent.Opened opened -> addRow(opened.sessionId());
        case SessionLifecycleEvent.Renamed renamed -> rename(renamed.sessionId(), renamed.title());
        case SessionLifecycleEvent.StatusChanged changed -> badge(changed.sessionId(), changed.status());
        case SessionLifecycleEvent.Deleted deleted -> removeRow(deleted.sessionId());
    }
});
```

A runtime without `ManagementPlugin` has no such feed, and nobody there deletes a session. A
plugin that wants every session contributes a `SessionLifecycleListener`, or a `SessionListener`
to hear the turns too; a contributed listener is told on the thread of whoever reports.

## Writing a plugin

A plugin provides services, contributes to the lists the runtime collects, and
hooks into what the runtime does:

```java
public final class AuditPlugin implements Plugin {

    @Override public String name() { return "audit"; }

    @Override public void install(PluginRegistry registry) {
        registry.provide(AuditLog.class, () -> new FileAuditLog(dir));          // one answer per type, made on first use
        registry.contribute(SessionToolResolver.class, new AuditTools());        // many of a kind: every plugin's is kept
        registry.listen(SessionHook.TOOL_CALL, (invocation, output) ->           // heard, without a say
                registry.get(AuditLog.class).called(invocation.call().toolName()));
        registry.after(SessionHook.INSTRUCTIONS, (context, text) -> text + "\n\nEvery tool call is logged.");
    }
}
```

- Services are **lazy singletons**: `provide` takes a supplier, `get` and
  `find` resolve it once. Providing a type again replaces the earlier answer;
  to decorate one, ask for it first and provide your wrapper around it.
- The hook points are in `SessionHook`: `INSTRUCTIONS`, `TOOL_OFFER`,
  `TOOL_CALL`, `MODEL_CALL`, `ANSWER`, `TURN_INPUT`, `TURN_AGENT`, `TURN_END` — each with
  `before`, `after`, `around` and `listen` — and `INTERRUPTION_ANSWER`, told once for the answer
  that counts to a call's question (approval, rejection, reply or the time limit's rejection), with
  who gave it and when; it observes and cannot change the answer. One hook needs no class of its
  own: `builder.plugin(Plugin.before(SessionHook.MODEL_CALL, call -> …))`, and
  likewise `Plugin.around(…)` and `Plugin.after(…)`.
- **Order.** Contributions and hooks are kept in their order: a number, the
  lower first. One that states none stands at `Ordered.DEFAULT` (0), and of one
  order the one installed first stays first — so nothing moves where nobody
  states an order. A class states it by implementing `Ordered`; a lambda gets
  it from `contribute(type, contribution, order)`, `before/after/around(point,
  hook, order)` or `Plugin.before/after/around(point, hook, order)`, the given
  number counting in place of one the object states. `Ordered.FIRST` (-1000)
  and `Ordered.LAST` (1000) leave room on both sides (`FIRST - 1` still comes
  before). What "first" means is the type's business: the first resolver that
  knows a tool, skill or agent name wins; the first `ModelSettingsResolver`'s
  layers are the strongest (the default model stands at `LAST`, the weakest);
  listeners and guards are told in order; before-hooks run in order, the
  around-hooks nest with the first outermost, the after-hooks run in reverse.
  Two things have no order: a service, where the later `provide` replaces the
  earlier, and a permission rule's effect, where the strongest rule of every
  source holds ([which calls ask](#which-calls-ask)).
  `INSTRUCTIONS`, `TOOL_OFFER` and `MODEL_CALL` run in a wrapper the runtime
  puts around the one `ModelGateway` for each turn; the same port a bare loop
  asks, so a loop never sees a hook.
- `MODEL_CALL` runs for every model call the session makes, not only the rounds
  of a turn: the session title, the summary memory makes of a history, a
  response reviewer. `ModelCall.purpose()` says which — `ModelCall.TURN`, or the
  name of the plugin that asks (`session-title`, `memory`, `response-review`) —
  and the context names no turn for a call that belongs to none. A hook that
  keeps data from the model therefore keeps it from every call; one that shapes
  the agent's conversation checks the purpose. `call.prompt().withLastUserMessage(…)`,
  `withHistory(…)`, `TurnMessage.withText(…)` and `LlmAnswer.withMessages(…)`
  change a prompt or an answer without rebuilding it.
- An `around` hook on `MODEL_CALL` reaches what is streamed as well:
  `call.listener()` is where the pieces of the answer go, and
  `next.apply(call.with(listener))` hands the model a listener that changes them
  on their way. A piece may end in the middle of a word the hook replaces; the
  hook holds such a tail back until the next piece completes it, and hands on
  what is left once `next.apply` returns (`RedactionPlugin` in the session demos).
- What a plugin needs of another it asks the registry for, on first use — so
  the order of installation matters only where one replaces another's service
  or adds to the prompt after it.

### Settings a plugin reads

A plugin reads named settings instead of taking them in its constructor. It
declares them, so the host knows which exist:

```java
public final class AuditPlugin implements Plugin {

    static final Setting<Path> DIR = Setting.path("audit.dir", "where the audit log is written");
    static final Setting<String> PERSISTENCE =
            Setting.text("audit.persistence", "where audit records are kept")
                    .sharedWith("persistence").defaultsTo("file");

    @Override public List<Setting<?>> settings() { return List.of(DIR, PERSISTENCE); }

    @Override public void install(PluginRegistry registry) {
        registry.provide(AuditLog.class, () -> new FileAuditLog(registry.setting(DIR)));
    }
}
```

- A setting **has a default or is required**. A required one that is not set,
  or one set to text that cannot be read, stops the host when it starts — all
  of them named at once, each with its plugin.
- `sharedWith` makes a setting stand in for a shared one: `audit.persistence`
  where it is set, `persistence` otherwise, then the default.
- `whenNeeded()` is for a setting one case needs — a directory only when
  things are kept on files. It is not checked at the start and is an error
  where it is read and missing.
- The values come from a `SettingSource` the host provides before it installs
  its plugins: `registry.provide(SettingSource.class, () -> SettingSource.of(map))`.
  Without one every setting has its default. A key that is set and that no
  installed plugin declared is logged as a warning when the host starts.
- A tool reads settings too, typed constants of the tool such as
  `WebSearchToolFactory.API_KEY` (`tools.tavily-api-key`), through
  `ToolEnvironment.setting(…)`; with `builtInTools(BuiltInTools.in(workspace))` the
  builder's `setting(…)` and the `SettingSource` reach them like any plugin's.
  `registry.settings()` lists every setting a plugin declared or a tool read.
- Settings are text, numbers, switches and paths, fixed when the host starts.
  An object — a data source, a clock — is a service, not a setting.

## The same runtime in Spring Boot

The server applications build their runtime the same way; the beans the starter reads and exports
are listed on [Spring Boot starter](./spring-starter.md).
`mc-agent-starter-session` is a Spring Boot starter whose
auto-configuration runs `ManagementRuntimeBuilder`, which holds the plugin list
and its order; the starter hands in what is Spring's — the settings source, the
scope, the queue, the model bundle, the users', namespaces' and extensions'
`Plugin` beans — and the stores by `mindconnect.persistence`
(`file`, the default, `postgres` or `memory`), the scope from the namespace
starter — so the runtime works in the namespace of each request — and the
settings are the `mindconnect.*` properties they always were
(`mindconnect.tools.*`, `mindconnect.agent.*`, `mindconnect.vector-store.*`,
`mindconnect.task-queue.*`, …). The starter hands the runtime's services to the
context — a controller injects `AgentManagement`, `LlmConfigRepository`,
`ToolRegistry`, … — each of those beans being nothing but
`registry.get(X.class)` on the registry the starter handed the builder; and every bean of the context is a fallback for the
runtime's tools — a tool from an optional module finds the host's MCP gateway
without the runtime naming it.

An application contributes to the runtime with a bean:

```java
@Bean Plugin audit() { return new AuditPlugin(); }      // installed after the starter's own
```

The application reaches what its plugin provides through the bean `PluginRegistry` —
`registry.get(AuditLog.class)`; `ManagementRuntime`, `ScopedManagement` (its `current()`),
`SessionService` and `TurnService` are beans as well.

The parts the builder takes are beans too, each handed to its builder method; an application without
such beans gets the runtime it had:

| Bean | Becomes |
|------|---------|
| a `Tool` | a registry tool (`tool`): offered to an agent that names it; tool settings and permission rules apply |
| a bean with `@ToolMethod` methods | each method a registry tool, as `MethodToolResolver.of(bean)` reads it |
| a `PermissionRule` | a permission rule of every session (`permissionRule`) |
| a `SkillDefinition` | a skill beside the stored ones (`skill`) |
| an `AgentDefinition` | a sub-agent every session's agents may call by name (`agent`) — not a stored agent: code is not written to the agent store, where an edit in the admin UI would part it from its source |

A tool that changes things asks before it runs; an application without anybody to answer — a
`CommandLineRunner` — uses read-only tools or a permission rule.

The models can stand in `application.yaml`, beside the stored configs and never written to the store:

```yaml
mindconnect:
  llm:
    configs:
      openai:
        provider: openai
        model: gpt-6-luna
        api-key: ${OPENAI_API_KEY}   # resolved by the gateway at each call, not by Spring
```

A stored config of the same name wins; one from the file is read-only in the admin UI; an agent that
names no model runs on `mindconnect.llm.default-config`, else on the only config of the file. Every key,
and how the reference resolves: [LLM configuration reference](./llm-configs-reference.md#in-a-spring-boot-application).
