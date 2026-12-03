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

Click an agent to open its **detail** view — three tabs: **Details** (with Edit
and Delete), **Tools (n)** and **Sessions**.

## Creating & editing an agent

The agent form lets you set the fields below. Saving applies only the fields
you changed: whatever the form cannot show of the agent — a line break in a
field, a sub-agent that no longer exists, the order of its skills — stays as it
is. The tool form works the same way, and refuses overrides that are no JSON
object instead of dropping them.

- **Name** and description.
- **Group** — the rubric the list files it under. `reviewer` is the one group
  with a meaning: only agents filed there are offered as Response Reviewers.
- **System prompt** — the agent's role and instructions — and an optional
  **Welcome Message**.
- **LLM Config** — which model it uses, picked from your
  [LLM Configs](./llm-configs.md) (e.g. `agent-default`, `claude-default`), or
  **Installation default** for the installation's model; a config the agent
  names that no longer exists is shown as missing.
- **Max Iterations** — the tool-loop budget per turn: how many times the model
  may ask for tools before it has to answer. When the cap hits, the agent answers
  in one last call without tools and a note under the answer says so (a lead
  that called it as a sub-agent reads the same note); raise it for agents that build, test and
  fix in one go (the workflow builder, deep research).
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

Tools are **not** part of this form — they're managed on the detail view's
Tools tab. Editing is the same form in "edit" mode; **Copy** pre-fills it from
an existing agent.

## Configuring tools

On the **Tools** tab you manage the agent's tool list — add the tools it's
allowed to call (e.g. `web_search`, `file_read`, `run_agent`) and remove ones
it shouldn't have. Each row shows the binding's **Overrides**, **Enabled**,
**Deferred** and **Approval** flags with View / Edit / Delete actions, and a
**test dialog** lets you run a tool with concrete arguments right there. The
tool catalogue itself lives in the [Tools](./tools.md) section.

**Approval** adds a question to every call of that tool by this agent. A tool
that changes something outside the conversation — `bash`, `file_write`,
`file_edit`, `code_execute`, `mail_send`, `calendar_create`, a workflow, every
MCP tool ([the list](../built-in-tools.md#which-tools-ask-first)) — asks
anyway, flag or not, unless the installation allows it: set
`mindconnect.agent.tools.permission-mode=ALLOW` (environment
`MINDCONNECT_AGENT_TOOLS_PERMISSION_MODE=ALLOW`) to let every tool no permission rule
covers run unasked, as all of them did before; `DENY` offers no such tool at
all. Unset, a tool that only reads runs and one that changes things asks.

## Sessions

The **Sessions** tab lists the agent's conversations (title, status, user,
started/completed, sortable). Here you can:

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
you can type your next message, and it is still there when the turn ends.
**Send** — and Enter — wait for the turn to finish; queuing a message during
a turn is not supported yet. The chat view also offers:

- **file attachments** on a turn, and a **Stop** button for a running stream
  (streams survive a page reload — you can re-attach);
- **tool-call approvals** — a tool flagged `needsApproval`, and a tool that
  changes things where the installation does not allow it, pause the turn with
  an approve/deny card. A sub-agent's request shows in the chat too, also one
  of a sub-agent running in the background, and its card names the sub-agent
  session that asks (`operator-1`). The card goes once the request is answered
  — here or in another tab; one nobody answers within the approval time limit
  is rejected, and a short note in the chat says so;
- **Regenerate** a turn, **delete from a message onward**, and clear the chat;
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
what they cost at the [prices](llm-configs.md#pricing) of the LLM configs,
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
