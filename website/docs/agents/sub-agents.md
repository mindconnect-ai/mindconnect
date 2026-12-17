---
title: Sub-agents
description: Let an agent hand tasks to other agents — in code, from agent files, in the background, and a lead that plans and checks their work.
---

# Sub-agents

Demos: `SubAgentDemo`, `BackgroundSubAgentDemo` and `LeadAgentDemo` in
`agents/demo/mc-agent-session-demo`; `ManagedSubAgentDemo` in `agents/demo/mc-agent-management-demo`
for stored agents.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles); for `ManagedSubAgentDemo` [`mc-agent-management-bundle`](./dependencies.md#the-bundles).

The model picks a sub-agent through a tool call:

```text
run_agent("web-researcher", "Research Qdrant")
```

An agent can call the agents its sub-agents name (`subAgents()` of its
definition, set with `withSubAgents(…)`), and no others: naming them is what gives it `run_agent`, `run_agents` and
`list_agents` in the first place, and an agent without one has none of them —
unless its session brings agents of its own, as a project does (below).
Agents marked `callable: false` in their metadata (formerly `callableByAgents`, still read) — the runtime's own helpers, like the
title generator — are never callable, whatever an agent's sub-agents say.

The sub-agents are one list on `AgentDefinition`: `withSubAgents(names)` sets the
whole list, replacing the one before, and `subAgents()` reads it. A stored agent
keeps them in its metadata under `subAgents`, and the REST API names them `subAgents` too; an
agent file of the earlier flat form ([Agent definition JSON](./agent-json.md)) names the same
list `callableAgents`, which the REST API still reads.

The sub-agent runs in its **own session** — own prompt, tools and model — does
its work, and returns the result. Sub-agents can call sub-agents recursively,
up to a depth of **5** (`mindconnect.agent.sub-agents.max-depth`); a call
beyond it fails with an error the calling agent reads. A sub-agent call has
no time limit: the calling turn waits until the sub-agent's turn has ended,
or until it is cancelled.

## Sub-agents in code and from a file

`SubAgentDemo`'s assistant has neither web access nor the stock list. It names two sub-agents, which
gives it `run_agent`: a web researcher given in code with `agent(…)`, and a stock keeper read from
`stock-keeper.md` with `agentDirectory(path)` — the file's front matter gives the description and the
tool, the file name is the agent's name:

```java
AgentDefinition researcher = AgentDefinition.of("web-researcher", "gpt-6-luna")
    .withDescription("Reads the web and reports what it says.")
    .withInstructions("Use web_search, then web_read on the most promising result if needed. Be brief and name the URL.")
    .withTools("web_search", "web_read");
AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
    .withDescription("Delegates what it cannot do itself.")
    .withInstructions("You have no web access and no stock list yourself. Hand the web to the web-researcher and "
        + "the stock to the stock-keeper, then answer in two sentences.")
    .withSubAgents("web-researcher", "stock-keeper");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    // One in code, one from a file: to the assistant they are the same.
    .agent(researcher)
    .agentDirectory(agents)
    .builtInTools(BuiltInTools.in(Files.createTempDirectory("sub-agent-demo")))
    .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
    .tool(MethodTool.of(new Warehouse()::inStock))
    .build();
```

The turn's listener hears the sub-agents the turn waits for too, each in its own session;
`delta.ofSubAgent()` tells their pieces apart from the assistant's.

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
does (`FileTaskQueuePlugin` with `task-queue.persistence=file`). `send_to_agent` to the session meanwhile is
steered into the running turn. An approval the background sub-agent needs is
asked on its own turn, which waits for it; the lead's turn does not show it,
but the lead's session does: its `SessionListener` is told `onWaiting(turn)` with the turn to answer
([Listening](./streaming.md#listening)),
`TurnService.getOpenInterruptions(leadSession)` lists it, and
`TurnService.submitResume(leadSession, answers)` answers it, with any other answers given at once. `TurnService.awaitIdle(leadSession, timeout)`
waits until the background sub-agent has ended and its answer has reached the lead and been dealt
with, or returns `NEEDS_APPROVAL` once it asks and nothing in the tree works any more. Unanswered, it is
rejected after the approval time limit (`agent.approval.time-limit`, 10
minutes by default), and the sub-agent goes on with that result.
Its start and end are told to the lead's listeners as a waiting sub-agent's
are: `sub_agent_started` when its turn begins and `sub_agent_done` when the
turn ends, however it ends — with its status (`COMPLETED`, `INCOMPLETE`,
`CANCELLED`, `FAILED`; in lower case over REST), its answer and, for one that
failed, the error — both from the sub-agent's session
and turn, with the lead turn that called it as `parentTurnId`. A listener of the lead's session and the
session's stream over SSE hear them; a turn that
outlives a restart where the task queue survives one tells its end in the
next process (its start was told in the one before).
`run_agents` always waits. A bare agent loop refuses `background`.
`BackgroundSubAgentDemo` shows it.

From `BackgroundSubAgentDemo`, whose lead hands slow research to a researcher and answers the user's
other question in the same turn:

```java
AgentDefinition lead = AgentDefinition.of("lead", "gpt-6-luna")
    .withDescription("Answers the user and has research done.")
    .withInstructions("""
        You answer the user. Research about the company goes to the sub-agent researcher, which is slow:
        start it with run_agent and "background": true, then answer whatever else the user asked at once,
        in the same turn. When a message "[sub-agent session ...]" arrives with the research, report it to
        the user in two sentences.
        """)
    .withSubAgents("researcher");
```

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

## Where an agent comes from

Every `AgentDefinition` carries its `source`, set by whoever supplies the
agent and never by its caller:

| `AgentSource` | The agent is |
|---|---|
| `MANAGED` | stored by the installation — created in the Admin UI, through the API or from the seeds |
| `USER` | a file in the user's own `agents` directory |
| `PROJECT` | a file in the session's `.mindconnect/agents/` |
| `INLINE` | built in code, from a directory a program was pointed at, or by a workflow step's inline spec |

A user's or a project's agent also carries its `file`, as its owner knows
it — `~/.mindconnect/agents/verifier.md`, `.mindconnect/agents/verifier.md` —
and never as a path of the server.

What it decides today is the model check: only a stored agent runs on its own
model for whoever may use it; any other agent, even under a stored agent's
name, asks `USE` on its model as well — see [Access](./permissions.md).

## A lead that plans and checks

`LeadAgentDemo`'s lead writes no text itself: it plans, hands the English text to a copywriter, checks
it with a tool only the lead has, asks for rework in the same sub-agent session with `send_to_agent`,
and has a translator do the German version. A sub-agent tells the lead something while it works
with `send_to_parent`:

```java
AgentDefinition lead = AgentDefinition.of("lead", "gpt-6-luna")
    .withDescription("Plans the work and has it done by sub-agents.")
    .withInstructions("""
        You lead a small team: the sub-agents copywriter and translator. You write no text yourself.
        For a task:
        1. Start your answer with "PLAN:" and the steps, one per line.
        2. Hand the English text to the copywriter with run_agent and session "copywriter-1".
        3. Check the copywriter's text with house_rule_violations. Write "CHECK:" and what it says.
        4. REWORK STEP: while the check finds something, call send_to_agent with session
           "copywriter-1". The copywriter still has its earlier text, so do not repeat it: say only
           what the check found. Then check the new text as in step 3.
        5. Once the check says none, hand the English text to the translator with run_agent and
           session "translator-1".
        6. Answer with "FINAL:", the English and the German text.
        For a message from a sub-agent: answer with the one word "Noted."; do not plan or hand out again.
        """)
    .withTools("house_rule_violations")
    .withSubAgents("copywriter", "translator");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    .agent(copywriter)
    .agent(translator)
    // Offered only to the agent that names it: the lead.
    .tool(MethodTool.of(LeadAgentDemo::houseRuleViolations))
    .build();
```

## The research-lead flow

The bundled `research-lead` agent works the same way: it decomposes a question, spawns
`web-researcher` sub-agents in parallel, has a `verifier` check the findings, and answers with one
cited report.

![Research-lead flow](/img/agents/research-lead-flow.svg)

![The agent runtime running the research-lead flow](/img/agents/sub-agents-flow.webp)

1. **Question** — "compare Qdrant, Weaviate and Milvus."
2. **Plan** — `research-lead` breaks it into sub-topics (`todo_write`).
3. **Research in parallel** — `run_agents` spawns one `web-researcher` per
   database; each runs `web_search` in its own session (page reading is
   delegated to `url-reader`, see below).
4. **Verify** — a `verifier` confirms or refutes the findings.
5. **Report** — the verified findings become one Markdown report, the answer.

## One level deeper: web-researcher → url-reader

Each `web-researcher` can itself delegate: one `url-reader` sub-agent per URL,
so a noisy page is read in isolation and only the relevant excerpts return.

![web-researcher delegates to url-reader](/img/agents/web-researcher-url-reader.svg)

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
