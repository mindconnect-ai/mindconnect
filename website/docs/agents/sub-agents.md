---
title: Sub-agents
sidebar_position: 2
---

# How sub-agents work

The model picks a sub-agent through a tool call:

```text
run_agent("web-researcher", "Research Qdrant")
```

An agent can call the agents its sub-agents name (`subAgents()` of its
definition, set with `subAgents(…)` of its builder), and no others: naming them is what gives it `run_agent`, `run_agents` and
`list_agents` in the first place, and an agent without one has none of them —
unless its session brings agents of its own, as a project does (below).
Agents marked `callableByAgents: false` — the runtime's own helpers, like the
title generator — are never callable, whatever an agent's sub-agents say.

The sub-agents are one list on `AgentDefinition`: `subAgents(names)` of its builder sets the
whole list, replacing the one before, and `subAgents()` reads it. A stored agent
keeps them in its metadata under `subAgents`; an agent file of the earlier flat
form ([Agent definition JSON](./agent-json.md)) and the REST API's update call
name the same list `callableAgents`.

The sub-agent runs in its **own session** — own prompt, tools and model — does
its work, and returns the result. Sub-agents can call sub-agents recursively,
up to a depth of **5** (`mindconnect.agent.sub-agents.max-depth`); a call
beyond it fails with an error the calling agent reads. Each sub-agent call
times out after 2 hours.

## Asking the same sub-agent again

Each sub-agent session has a name, unique among its caller's: the one the
lead agent passes as `session` (`run_agent("copywriter", "...", session:
"copywriter-1")`), or `<agent>-1`, `<agent>-2`, … made up per calling
session. The answer comes under a line `[sub-agent session <name>]`, which is not part of the answer. With
`send_to_agent(session, message)` the lead sends a message into that session:
the sub-agent still has what it wrote and read there, so a rework request
says only what to change. When the sub-agent's session is idle, the message
is a new turn there and its answer is the call's result; when a turn runs
there, the message is steered into it and the call returns at once — the
answer comes with the call that started that turn. Only the caller's own
sub-agent sessions can be reached; a name given twice is refused. A bare
agent loop keeps no sessions and has neither the name nor `send_to_agent`.

## A sub-agent in the background

On the session level `run_agent` takes `background: true`: the sub-agent's
session is opened and its turn started, and the call returns at once with
`[sub-agent session <name>]` and a short note, so the lead's turn goes on.
The sub-agent's turn is a turn of its own in its session, not part of the
lead's: cancelling the lead's turn does not stop it. When it ends, its answer
is delivered into the lead's session under the same line — steered into the
lead's turn if one has not ended, otherwise as a new turn of the lead, as a
`send_to_parent` message is; a turn that failed or was cancelled is reported
the same way, as an error. A task of the queue waits for the turn and
delivers the answer, so the delivery survives a restart where the task queue
does (`FileTaskQueuePlugin`). `send_to_agent` to the session meanwhile is
steered into the running turn. An approval the background sub-agent needs is
asked on its own turn, which waits for it; the lead's turn does not show it,
but the lead's session does: its `SessionListener` is told `waiting(turn)` with the turn to answer
([Listening](./embedding.md#listening)),
`TurnService.getOpenInterruptions(leadSession)` lists it, and
`TurnService.submitResume(leadSession, answers)` answers it, with any other answers given at once. `TurnService.awaitIdle(leadSession, timeout)`
waits until the background sub-agent has ended and its answer has reached the lead and been dealt
with, or returns `NEEDS_APPROVAL` once it asks and nothing in the tree works any more. Unanswered, it is
rejected after the approval time limit (`agent.approval.time-limit`, 10
minutes by default), and the sub-agent goes on with that result.
Its start and end are told to the lead's listeners as a waiting sub-agent's
are: `sub_agent_started` when its turn begins and `sub_agent_done` with its
answer when the turn comes to an outcome, both from the sub-agent's session
and turn, with the lead turn that called it as `parentTurnId`. A turn that
failed or was cancelled ends with its own `error` or `cancelled` instead,
also as with a waiting sub-agent. A listener of the lead's session and the
session's stream over SSE hear them; a turn that
outlives a restart where the task queue survives one tells its end in the
next process (its start was told in the one before).
`run_agents` always waits. A bare agent loop refuses `background`.
`BackgroundSubAgentDemo` shows it.

![Sub-agent recursion](/img/agents/sub-agent-recursion.svg)

## Agents a project brings with it

A registry every project shares is the wrong place for a reviewer that knows
*this* codebase's rules. Those agents live beside the code, in
`.mindconnect/agents/` in the session's working directory, one Markdown file
each:

```markdown title=".mindconnect/agents/verifier.md"
---
name: verifier
description: Checks that a change really builds and its tests pass
tools: bash, file_read, grep
model: claude-haiku-default
---
You verify. Run the build and the tests, then say what you ran and what came
back. Never report success you have not seen.
```

Everything above the body is optional: without `name` the file name is the
name, without `model` it runs on the caller's, without `tools` it keeps the
caller's own — while `tools: []` keeps none. The body is the system prompt.
`tools` and `disallowedTools` take either form, a comma list or an indented
block:

```yaml
tools:
  - bash
  - file_read
```

With `ProjectAgentPlugin` installed (`mc-agent-session-directory`), an agent working
in such a directory is offered `run_agent` — and on the session level
`send_to_agent` — for them without naming them as sub-agents.
`run_agent` finds them by name,
`list_agents` shows them first, and a project agent shadows a registered one
of the same name for that session. A program opens a session in a directory
with `SessionSpec.of(agent).inDirectory(path)`; the directory is kept under
`Session.WORKING_DIRECTORY` (`workingDirectory`).

They are read from the directory each time a call resolves one, so an edit
lands on the next call. A sub-agent already running keeps the definition it
started with.

:::info What a project agent may do
Its tools are **the caller's own, narrowed**: `disallowedTools` takes some
away, `tools` keeps the ones it names, and naming a tool the caller does not
have grants nothing. Each tool keeps the approval the caller's binding gives
it, so a project cannot wave `bash` through. A tool the caller left to tool
search stays deferred, and tool search only ever finds those, so it cannot
look further tools up either.

That is what makes opening someone else's repository safe: the file can only
narrow what the agent calling it was already allowed to do. It is not subject
to the caller's sub-agents, though — that list curates the
registry, and this agent comes from the same directory whose instructions the
caller is already following. What it calls in turn is: it inherits the
caller's sub-agents along with its tools, so an agent limited to two others cannot
reach a third by way of a file in the repository.
:::

## Why delegate?

- **Decompose** complex tasks into focused sub-tasks.
- **Parallelism** — several sub-agents work at once.
- **Specialization** — each sub-agent has a tailored prompt and toolset.
- **Smaller main context** — the orchestrator only sees results, not every
  intermediate tool call.

## The call as a comic

A travel agent delegating flight search to a specialized sub-agent — the same
shape as `research-lead` calling `web-researcher`:

![Sub-agent call](/img/agents/sub-agent-call-comic.svg)
