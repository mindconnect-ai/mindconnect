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

`MODEL_CALL` runs for every model call the session makes, not only the rounds of a turn: the
session title, the summary memory makes of a history, a response reviewer. `ModelCall.purpose()`
says which — `ModelCall.TURN` or the name of the plugin that asks — and the context names no turn for
a call that belongs to none. A hook that keeps data from the model therefore keeps it from every
call; one that shapes the agent's conversation checks the purpose. `call.prompt().withLastUserMessage(…)`,
`withHistory(…)`, `TurnMessage.withText(…)` and `LlmAnswer.withMessages(…)` change a prompt or an
answer without rebuilding it.

`RedactionDemo` goes further with a plugin of its own, `RedactionPlugin`: names, e-mail addresses and
phone numbers are replaced by placeholders on the way to the model — in the streamed pieces too — and
put back on the way out, so the tool and the user see the originals. It is an `around` hook, which
reaches what is streamed as well: `call.listener()` is where the pieces of the answer go, and
`next.apply(call.with(listener))` hands the model a listener that changes them on their way. A piece
may end in the middle of a word the hook replaces; the hook holds such a tail back until the next
piece completes it, and hands on what is left once `next.apply` returns.

## Writing a plugin

What a plugin is, the registry it is installed in and the order of installation are on
[Plugins and the plugin registry](./plugins.md); every point a hook can attach to is on
[Hook points](./hook-points.md). The steps:

1. **Write a class implementing `Plugin`**, with a stable name and an `install` that registers what
   it brings. From `RedactionPlugin` (excerpt):

   ```java
   @Override
   public String name() {
       return "redaction";
   }

   @Override
   public void install(PluginRegistry registry) {
       registry.around(SessionHook.MODEL_CALL, (call, next) -> {
   ```

   One hook or a few services need no class: `Plugin.before(point, hook)` as above, or
   `Plugin.of(name, registry -> …)`.

2. **Hand it to the builder** with `plugin(…)`, as `RedactionDemo` does:

   ```java
   .plugin(redaction)
   ```

   A plugin in a jar of its own can instead be listed in
   `META-INF/services/ai.mindconnect.plugin.Plugin`
   ([found on the class path](./plugins.md#plugins-found-on-the-class-path)); in Spring Boot it is
   a `Plugin` bean.

3. **Declare the settings it reads** in `settings()`
   ([settings a plugin declares](./plugins.md#settings-a-plugin-declares)), and give their values
   as below.

### Giving a plugin its settings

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

The `SettingSource` is provided in the registry before the runtime installs its plugins; the
builder's `setting(…)` counts ahead of it, and `registry.settings()` lists every setting a plugin
declared or a tool read. With `builtInTools(…)` the same values reach the built-in tools. Without a
registry of one's own, the builder's `settingSource(source)` hands the source over directly.

Permission rules — which tools may run, ask or are refused — are on
[Approvals and questions](./approvals.md#which-calls-ask); rules and model settings from
`settings.json` files on [Coding harness on a home directory](./coding-harness.md#settings-files).
