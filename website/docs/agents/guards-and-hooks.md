---
title: Guards and hooks
description: Check what goes in and out of a turn, refuse or change tool calls, change what the model reads, write a plugin of your own, and the settings plugins read.
---

# Guards and hooks

Demos: `GuardDemo`, `BashGuardDemo`, `RedactionDemo`, `ModelCallHookDemo` and `SettingsDemo` in
`agents/demo/mc-agent-session-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

## Input and output guards

An input guard checks a message before it reaches the model, an output guard an answer before it
leaves. From `GuardDemo`, which refuses rude input and adds a disclaimer to every answer:

```java
.inputGuard(input -> input.request().text().toLowerCase().matches(".*\\b(idiot|damn)\\b.*")
    ? TurnAdmission.refuse("please keep it polite")
    : TurnAdmission.admit(input.request()))
.outputGuard((context, answer) -> answer.withText(answer.text() + " (This is not investment advice.)"))
```

A refused message throws a `TurnRefusedException` from `run`, `submit` and `ask`, whose `reason()` is
what the guard said; like the loop's `TurnFailedException` and `TurnNotCompletedException` it is a
`TurnException`, and the REST APIs answer it with 400. An input guard reads the text with
`request().text()`; an output guard changes the answer with `answer.withText(…)`, which keeps its id
and metadata.

## A hook at the tool call

One hook needs no class of its own: `Plugin.before(point, hook)`. `BashGuardDemo` answers in the
tool's place when a bash command contains a forbidden pattern; the model reads the refusal as the
tool's result:

```java
.permissionRule(PermissionRule.allow("bash"))
// The guard: answers in the tool's place when a bash command contains a forbidden pattern.
.plugin(Plugin.before(SessionHook.TOOL_CALL, invocation -> {
    String command = String.valueOf(invocation.call().arguments().get("command"));
    return invocation.call().toolName().equals("bash") && forbidden.stream().anyMatch(command::contains)
        ? BeforeOutcome.stop(ToolOutput.failed("Refused by the bash guard: " + command))
        : BeforeOutcome.proceed(invocation);
}))
```

## Changing what the model reads

A hook on `MODEL_CALL` changes the prompt, not what the session keeps. `ModelCallHookDemo` adds
"Answer in German." to the last user message of every call; the session still stores the question as
the user wrote it:

```java
.plugin(Plugin.before(SessionHook.MODEL_CALL,
    call -> BeforeOutcome.proceed(call.with(inGerman(call.prompt())))))
```

```java
private static LlmPrompt inGerman(LlmPrompt prompt) {
    return prompt.withLastUserMessage(message -> message.withText(message.text() + "\nAnswer in German."));
}
```

`RedactionDemo` goes further with a plugin of its own, `RedactionPlugin`: names, e-mail addresses and
phone numbers are replaced by placeholders on the way to the model — in the streamed pieces too — and
put back on the way out, so the tool and the user see the originals.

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
  source holds ([which calls ask](./approvals.md#which-calls-ask)).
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

`SettingsDemo` provides a source, sets one value in code ahead of it, and lists every setting of the
runtime:

```java
PluginRegistry registry = new DefaultPluginRegistry();
registry.provide(SettingSource.class, () -> SettingSource.of(Map.of(
    "agent.sub-agents.max-depth", "2",
    "agent.tools.permission-mode", "ask")));

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    .registry(registry)
    .builtInTools(BuiltInTools.in(Files.createTempDirectory("settings-demo")))
    // In code, ahead of the source: 3, not the source's 2.
    .setting(SubAgentPlugin.MAX_DEPTH, 3)
    // Not set where the variable is not: the tool keeps its default and web_search is not offered.
    .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
    .build()) {
```

Permission rules — which tools may run, ask or are refused — are on
[Approvals and questions](./approvals.md#which-calls-ask); rules and model settings from
`settings.json` files on [Coding harness on a home directory](./coding-harness.md#settings-files).
