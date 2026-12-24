---
title: Agents
sidebar_position: 1
---

# Agents

The **Agents** section manages agent definitions. An agent is *system prompt +
LLM config + tools*.

## Agent list

The list shows every agent, with a search box, pagination and the agent's LLM
config as a badge. From here you can:

- **New Agent** — create a new agent definition.
- **Chat** — start a session with the agent in one click.
- **Copy** — duplicate an existing agent as a starting point for a variant.
- **Delete** — remove an agent.

Click an agent to open its **detail** view — the tabs **Details** (with Edit
and Delete), **Tools (n)**, **Sessions** and **Memory**, what the agent keeps
about users.

## Creating & editing an agent

The agent form lets you set the fields below. Saving applies only the fields
you changed: whatever the form cannot show of the agent — a line break in a
field, a sub-agent that no longer exists, the order of its skills — stays as it
is. The tool form works the same way, and refuses overrides that are no JSON
object instead of dropping them.

- **Name** and description.
- **Group** — the rubric the list files it under. `reviewer` is the one group
  with a meaning: only agents filed there are offered as Response Reviewers —
  and an **Icon**.
- **System prompt** — the agent's role and instructions — and an optional
  **Welcome Message**.
- **LLM Config** — which model it uses, picked from your
  [LLM Configs](./llm-configs.md) (e.g. `agent-default`, `claude-default`). Every
  agent names one: a new agent starts on the installation's default config
  (`mindconnect.llm.default-config`), where there is none on nothing, and saving
  it without a config is refused. A config the agent names that no longer exists
  is shown as missing.
- **Max Iterations** — the tool-loop budget per turn: how many times the model
  may ask for tools before it has to answer. When the cap hits, the agent answers
  in one last call without tools and a note under the answer says so (a lead
  that called it as a sub-agent reads the same note); raise it for agents that build, test and
  fix in one go (the workflow builder, deep research).
- **Max tool result chars** — how much of one tool result the model is shown at
  a time; it reads on with `fetch_tool_result`.
- **Memory (JSON)** — how the history is fitted into the model's context, see
  [Memory](../memory.md).
- **Skills** — which [skills](../skills.md) the agent may load: all, specific
  ones (a checkbox per skill appears), or none.
- **Sub-agents** — the agents this one may hand work to, a
  checkbox per candidate. Naming any gives it `run_agent`, `run_agents` and
  `list_agents`.
- **Callable by other agents** — off for the runtime's own helpers, so no
  agent is offered them as a sub-agent.
- **Response Reviewers** — the agents an answer passes through before the user
  sees it, in the order of the ticked rows (move them up and down). Offered:
  the agents in the `reviewer` group.
- **Voice** — the section at the end: **Speech to text** and **Text to
  speech**, the LLM configs a [voice conversation](../voice.md#per-agent) with
  this agent transcribes and speaks with (dictation in the chat transcribes with
  the first too). Offered: the configs of that type, and the aliases that lead
  to one. **Default** is the installation's. A config the agent names that no
  longer exists is shown as missing and stays chosen until you pick another.
  **Greeting** is a text the agent says when a voice conversation opens, before
  the user says anything ([Greeting](../voice.md#greeting)); empty for none.
  Saving keeps the other entries of the agent's `voice` metadata.

Tools are **not** part of this form — they're managed on the detail view's
Tools tab. Editing is the same form in "edit" mode; **Copy** pre-fills it from
an existing agent.

## Configuring tools

On the **Tools** tab you manage the agent's tool list — add the tools it's
allowed to call (e.g. `web_search`, `file_read`, `run_agent`) and remove ones
it shouldn't have. Each row shows the binding's **Availability** in this
installation, its **Overrides** and the **Deferred** and **Approval** flags with
View / Edit / Delete actions, and a
**test dialog** lets you run a tool with concrete arguments right there. The
tool catalogue itself lives in the [Tools](./tools.md) section.

**Approval** adds a question to every call of that tool by this agent. A tool
that changes something outside the conversation — `bash`, `file_write`,
`file_edit`, `code_execute`, `mail_send`, `calendar_create`, a workflow, every
MCP tool ([the list](../built-in-tools.md#which-tools-ask-first)) — asks
anyway, flag or not, unless the installation allows it: set
`mindconnect.agent.tools.permission-mode=ALLOW` (environment
`MINDCONNECT_AGENT_TOOLS_PERMISSION_MODE=ALLOW`) to let every tool no permission rule
covers run unasked; `DENY` offers no such tool at all. Unset, a tool that only reads runs and one that changes things asks.

## Sessions

The **Sessions** tab lists your conversations with the agent (title, status,
user, started). Here you can:

- **New Session** — start a fresh conversation with this agent.
- **Open** — continue an existing session where you left off.
- **Usage** — what the session's model calls used and cost, its sub-agents'
  sessions included (see [Usage and cost](#usage-and-cost)).
- **Delete** — remove a session.
- **Usage of all sessions** — the same for all your sessions of this agent
  together.

Opening or starting a session takes you into the chat view, where you see
streamed responses, tool calls and sub-agent runs. Until the first words of a
reply arrive, a typing bubble with three animated dots stands where the reply
will appear (screen readers hear "The assistant is typing"; with reduced
motion the dots stay still). While a turn runs the message field stays open:
**Send** — and Enter — says the message into the running turn, which takes it up
before the model is asked again; **Send after this turn** (Alt+Enter) sends it as
the next turn. What waits is listed, each with **Take back**
([Steering and follow-ups](../steering.md)).

A message that begins with a slash and a known name is a command line. Five
commands act on the chat itself, without the model being asked:

| Command | What it does |
|---|---|
| `/new` | starts a new chat |
| `/fork-as-child` | branches the chat off into a chat under it, as **Branch off** does |
| `/compress` | summarises the earlier messages now, to make room in the model's context |
| `/cd <path>` | makes the path the chat's working directory, under the same rules as the directory dialog; `/cd` alone opens that dialog |
| `/model` | opens *Agent, model & prompt* |

`/<skill> <request>` names one of the [skills](../skills.md) the chat's agent
may load: the message is sent as typed, with a line under it that tells the
agent to load that skill first. A command wins a name over a skill. Anything
else that begins with a slash — a path, say — is sent as an ordinary message.
While a turn runs, a skill line is sent like any other message; a command is
not run then, and a note says it is available once the turn has ended. A module adds a command
of its own by contributing a `ChatCommand` to the plugin registry
(`registry.contribute(ChatCommand.class, …)`).

The chat view also offers:

- **file attachments** on a turn, and a **Stop** button for a running stream
  (streams survive a page reload — you can re-attach);
- **a card for every question** a tool call asks. A tool flagged
  `needsApproval`, and a tool that changes things where the installation does
  not allow it, asks whether it may run: **Reject**, **Allow once** or, where it
  counts, **Allow for this session**. An agent that asks you something
  (`ask_user`) shows its question with a field for your answer in words. The
  calls beside the one that asks run on meanwhile. A sub-agent's question shows
  in the chat too, also one of a sub-agent running in the background, and its
  card names the sub-agent session that asks (`operator-1`). The card goes once
  the question is answered — here, in another tab or over the REST API. An
  approval nobody answers within the
  [approval time limit](../environment-variables.md#runtime-configuration-spring-properties)
  is rejected, and the call's own card then says *approval timed out*;
- **Regenerate** a turn and **delete from a message onward** — refused while the
  messages belong to a turn that has not ended, one that waits for an answer
  included;
- inspectors for **working memory** (with a manual Compress action),
  **traces** (each call with its tokens and its cost), **usage and cost** and
  **todos** — open to the session's owner and to an admin of its namespace;
  anybody else is told there is no such session — and **files**, the session's
  directories (working directory, additional directories, its own) to browse,
  with view and download for what the agent wrote there with `bash` or
  `code_execute`; only the session's owner sees them;
- a **Parent Session** link when you're inside a sub-agent's session.

A session keeps the agent as it was when the session began: editing the agent
later does not change a session that is already open. What you change in the
chat itself — the model and prompt under *Agent, model & prompt*, tools and
sub-agents behind the composer's "+" — changes this chat's copy of the agent
only, and the header then reads *changed in this chat*. When the agent was
edited after the session began, opening the session shows a hint: the agent
has changed since this session began, with **Start a new session with this
history** — a new session with everything said so far, on the agent as it is
now; the chat's own changes are not carried over, and the hint says so when
there are any. **Dismiss** hides the hint until the session is opened again.
A session whose agent was deleted says so and keeps running on its copy.

### Usage and cost {#usage-and-cost}

The usage dialog shows the session's tokens — input and output, and the
cached input and reasoning inside them where the provider reports them — and
what they cost at the [prices](./llm-configs.md#pricing) of the LLM configs,
the session's sub-agent sessions included. The cost is summed per currency and
rounded to four decimals; where a model has no price on the day it was used,
the dialog says *unknown* and names the config, model and day. **Per model**
breaks it down by config, model and UTC day.

The list does not show a cost column: counting a session reads all its
messages and those of the sessions under it, so it is counted when you ask,
for one session or for all of them.

## See also

- [Bundled agents](../bundled-agents.md) — the agents that ship by default.
- [Sub-agents](../sub-agents.md) — how one agent calls another.
