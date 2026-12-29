---
title: Hook points
description: Every place in a turn a plugin can step in — when it fires, what a hook receives and may change — and how before, around, after and listen hooks of several plugins compose.
---

# Hook points

A hook point is a named place where plugins step in (`HookPoint<C, R>`: `C` goes in, `R` comes out).
The points of a turn are the constants of `SessionHook` (`mc-agent-session-api`). What a plugin is
and how it registers hooks is on [Plugins and the plugin registry](./plugins.md); worked examples are
on [Guards and hooks](./guards-and-hooks.md).

## Where they fire

Every point is of the **session** level: the session runtime fires them, and so do the management
runtime and the Spring starter, which run their turns on it. The management level adds no points of
its own. A bare **loop** fires none: `INSTRUCTIONS`, `TOOL_OFFER` and `MODEL_CALL` run in a wrapper
the session runtime puts around the loop's one `ModelGateway` for each turn, so the loop never sees a
hook. What a bare loop offers instead are its ports, such as the `AgentRoundAdvisor` in its
`TurnContext` ([capabilities](./capabilities.md)).

## The points

In the order a turn passes them:

| Point | Fires | Receives → returns | A hook may | Used by | Demo |
|---|---|---|---|---|---|
| `TURN_INPUT` | once, when a turn is submitted, before it exists | `TurnInput` (session, request) → `TurnAdmission` | `before`: rewrite the request, or stop with `TurnAdmission.refuse(reason)` — the caller gets a `TurnRefusedException` | `InputGuardPlugin`, `AttachmentPlugin` | `GuardDemo` (`inputGuard`) |
| `TURN_AGENT` | once, when the turn is accepted | `TurnAgentContext` (session id, user, parent, the session's agent) → `AgentDefinition` | `after`: lay something over the session's agent, such as the tools its user keeps; every later hook reads this agent as `AgentContext.agent()` | `ToolRegistryPlugin` | `UserMcpDemo` |
| `INSTRUCTIONS` | before each model call of the turn | `AgentContext` (session, agent, turn id) → `String` | `after`: add to the instructions | `DateTimePlugin`, `SkillPlugin`, `MemoryPlugin`, `UserMemoryPlugin`, `DirectoryPromptPlugin`, `AttachmentPlugin` | — |
| `TOOL_OFFER` | before each model call of the turn | `AgentContext` → `List<ToolDefinition>`, starting from the tools the agent names | `after`: take tools away or add its own; then the runtime removes what a permission rule denies and keeps the turn's answer tool | `SkillPlugin`, `ToolSearchPlugin`, `SubAgentPlugin`, `ToolResultPlugin`, `AttachmentPlugin`, `ProjectWorkflowPlugin`, `AccessPlugin` (`ToolAccessHook`) | `ToolBindingDemo` |
| `MODEL_CALL` | at every model call the session makes: each round of a turn, and the calls plugins make on their own (`ModelCall.purpose()`: `turn`, `session-title`, `memory`, `response-review`) | `ModelCall` (context, prompt, purpose, listener) → `LlmAnswer` | `before`: rewrite the prompt the model is sent, not what the session keeps; `around`: change the prompt, the answer and the streamed pieces | `MemoryPlugin`, `ToolResultPlugin`, `AttachmentPlugin` | `ModelCallHookDemo`, `RedactionDemo`, `CompanyPolicyDemo` |
| `TOOL_CALL` | at each tool run; a rejected call reaches none | `ToolInvocation` (context, call, approving answer) → `ToolOutput` | `before`: stop with an output of its own, which the model reads as the tool's result; `after`: change or act on the output | `PermissionPlugin` (`before`), `SkillPlugin`, `TodoPlugin` (`after`) | `BashGuardDemo`, `CompanyHarnessDemo` |
| `INTERRUPTION_ANSWER` | once a question of a tool call has the answer that counts — approval, rejection, reply or the time limit's rejection — after it is written onto the question | `AnsweredInterruption` (context, question, answer, who, timed out, when) → `TurnMessage` (the stored question) | listen only: nothing here changes the answer, and a failing hook is logged while the answer stands; the place a rejection is seen | — | — |
| `ANSWER` | when a round ends with the turn's final answer, before it is stored | `AgentContext` → `TurnMessage` | `after`: replace the answer | `OutputGuardPlugin` | `GuardDemo` (`outputGuard`) |
| `TURN_END` | once the turn is over, whether it answered, failed or was cancelled | `AgentContext` → `Turn` | listen only: the turn has ended | `SessionTitleGeneratorPlugin` | — |

`TOOL_CALL` runs inside [the point of every tool call](#the-points-of-every-tool-call), `ToolHook.CALL`:
a call stopped there reaches no `TOOL_CALL` hook.

The demos are in `agents/demo`: the session ones in `mc-agent-session-demo`, `ToolBindingDemo` in
`mc-agent-management-demo`, `CompanyPolicyDemo` and `CompanyHarnessDemo` in
`mc-agent-directory-demo`, `UserMcpDemo` in `mc-agent-mcp-demo`.

## The points of every tool call

`ToolHook.CALL` (`mc-agent-tool-api`) is of the **tools** level: it is run around a tool call whoever
makes it, a turn of a session or a caller that has no conversation. A turn runs it around `TOOL_CALL`,
so its `before` hooks decide first. `ToolHook.LISTING` is what `TOOL_OFFER` is in a turn, for a caller
without one.

| Point | Fires | Receives → returns | A hook may | Used by |
|---|---|---|---|---|
| `ToolHook.LISTING` | when tools are listed for a caller outside a turn, which has `TOOL_OFFER` | `ToolCallScope` → `List<ToolDefinition>` | `after`: take tools away | `AccessPlugin` (`ToolAccessHook`) |
| `ToolHook.CALL` | at each tool run, outside `TOOL_CALL` | `ToolExecution` (call, binding, `ToolCallScope`: user, session id, agent id, directories) → `ToolOutput` | `before`: stop with an output of its own; `around`, `after`: change or act on the output | `AccessPlugin` (`ToolAccessHook`, `before`) |

Which of the two a hook belongs to follows from what it reads. A guard that must hold for every caller
and needs only the call, the user and the directories registers at `ToolHook.CALL`. What needs the
session, the agent or the turn — a question to the user, the turn's skills — registers at
`SessionHook.TOOL_CALL`, and does not run for a call outside a turn. The session id of a
`ToolCallScope` is the key of what tools keep between calls; outside a turn no stored session need
have it.

## The four kinds of hook

Each point takes all four; the table above names the kinds that make sense there.

| Kind | Signature | Does |
|---|---|---|
| `before` | `BeforeHook<C, R>`: `C → BeforeOutcome` | sees what goes in; `BeforeOutcome.proceed(context)` lets it pass, changed or not, `BeforeOutcome.stop(result)` ends the run with a result and the work never happens |
| `around` | `AroundHook<C, R>`: `(C, next) → R` | wraps the work itself; calls `next.apply(context)` or, by not calling it, replaces the work — for timing, retrying, caching, changing both sides |
| `after` | `AfterHook<C, R>`: `(C, R) → R` | sees what went in and came out, returns the result from here on |
| `listen` | `BiConsumer<C, R>` | told how every run ended, a stopped one too; has no say |

A plugin registers them with `registry.before/around/after/listen(point, hook)` in `install`, or as a
plugin of its own with `Plugin.before/around/after(point, hook)`.

## How hooks of several plugins compose

One run of a point (`PluginRegistry.run`):

1. the **before** hooks, in order; each gets the context the one before it let pass, and the first
   that stops ends the run with its result;
2. the **work**, inside the **around** hooks, the first in order outermost;
3. the **after** hooks, in reverse order — who came first before the work comes last after it, as
   nested calls would; they are not called for a stopped run;
4. the **listeners**, always, in the order registered, also for a stopped run.

"In order" means the lower order number first and, of one number, the hook registered first. A hook
stands at the order it states by implementing `Ordered`, at the `order` passed to the registering
method, else at `Ordered.DEFAULT` (0) — so with no orders stated, hooks run in installation order
([install order](./plugins.md#install-order)).

A `before`, `around` or `after` hook that throws fails the run. A listener that throws is logged and
breaks nothing.

## A point of your own

`HookPoint.of(name)` declares a point; the registry keeps no list of them, and the name is the
point's identity. `registry.run(point, context, work)` runs the hooks around `work`. `UserMcpDemo`
runs two of the session's points itself to show what a session would be offered (excerpt):

```java
AgentDefinition turnAgent = registry.run(SessionHook.TURN_AGENT, TurnAgentContext.of(session), ignored -> agent);
```
