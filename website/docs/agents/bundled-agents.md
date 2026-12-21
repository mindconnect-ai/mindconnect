---
title: Bundled agents
sidebar_position: 9
---

# Bundled agents

The Admin UI and the CLI ship the same set of agent definitions
(`initial-data/agent-definitions/` of `agents/platform/mc-agent-seeds`) — the
Admin UI adds one extra, `Summarizer`, in its own resources. They're loaded on first start and you can edit or add to
them.

An agent is *system prompt + LLM config + tools*. All of them reference the
[`agent-default`](./llm-configs-reference.md) LLM config, an alias that
delegates to `openai-default` out of the box — repoint the alias and every
bundled agent follows.

## Assistants & orchestrators

| Agent | What it does | Key tools |
|-------|--------------|-----------|
| **default-chat** | What a chat runs on when it was not started from an agent: runs commands, reads and writes files, searches the web, reads documents, remembers the user. | `bash`, `file_*`, `web_search`, `document_read`, `code_execute`, `memory_*`, `todo_write`, `gmail_*`; calls `url-reader`, `explorer`, `presentation-builder` |
| **coding-assistant** | Works in a code project: finds its way around, edits files, runs builds and tests, looks up documentation on the web. | `grep`, `glob`, `file_*`, `bash`, `process_*`, `todo_write`, `web_search`, `web_read`; calls `explorer` |
| **planner** | Orchestrator: decomposes a large task into sub-tasks and delegates each to a specialized sub-agent. | `todo_*`; calls `explorer`, `code-analyst`, `document-analyst`, `web-researcher`, `verifier` |
| **research-lead** | Research orchestrator: splits a question into sub-topics, dispatches them to `web-researcher` **in parallel**, then verifies and writes a report. | `todo_*`; calls `web-researcher`, `verifier` |

An agent that names sub-agents has `run_agent`, `run_agents` and `send_to_agent` from the
runtime ([sub-agents](./sub-agents.md)).

See the [research-lead flow](./sub-agents.md#the-research-lead-flow) for `research-lead` end to
end.

## Web research sub-agents

| Agent | What it does | Key tools |
|-------|--------------|-----------|
| **web-researcher** | Focused web research; finds pages and delegates reading them to `url-reader`, returns structured findings. | `web_search`; calls `url-reader` |
| **url-reader** | Reads **one** web page (static or JS-rendered) and returns only the relevant excerpts. | `web_read`, `web_read_browser` |
| **verifier** | Adversarial check: given a claim and its evidence, tries to **refute** it. | `web_read`, `file_read`, `grep`, `document_read`, `document_grep`, `bash` |

## Code & filesystem sub-agents

| Agent | What it does | Key tools |
|-------|--------------|-----------|
| **explorer** | Read-only sweep of the filesystem/codebase to locate files and naming conventions. | `glob`, `grep`, `file_list`, `file_read`, `bash` |
| **code-analyst** | Read-only deep analysis: reads code and explains how it works. | `file_read`, `glob`, `grep`, `file_list`, `bash`, `file_edit` |
| **file-finder** | Locates files by name, type or location hint. | `file_list`, `glob`, `grep` |
| **document-analyst** | Answers questions over long documents (PDF, Word) using outline/grep/page-range tools. | `document_outline`, `document_grep`, `document_read` |

## Office sub-agents

| Agent | What it does | Key tools |
|-------|--------------|-----------|
| **presentation-builder** | Builds **one** PowerPoint deck from a brief — or revises one through the spec it saved beside it — in the chat's working directory, and returns only the path and slide titles. `default-chat` hands it presentations, so the drafting stays out of the chat's context. Ships with the `pptx-builder` skill. | `code_execute`, skill `pptx-builder` |

## Creative

| Agent | What it does |
|-------|--------------|
| **Poet** | Crafts poems on any topic. |

## Internal helpers

Helpers for one text at a time. No agent is offered them as a sub-agent
(`"callable": false` in `definition.metadata`), and the runtime's own titles and summaries need
none of them:

| Agent | What it does |
|-------|--------------|
| **conversation-summarizer** | Summarizes older turns of a conversation. |
| **tool-summarizer** | Compresses a large tool result. |
| **Summarizer** | Writes concise Markdown summaries of any text it is given (Admin UI only). |
| **title-generator** | Generates a short conversation title from the first message. |
| **answer-relevance-checker** | Reviews a draft answer for relevance; runs where an agent names it in `reviewers` (`definition.metadata`). |

## Tools that ask first

Of the bundled agents' tools, `bash`, `file_write`, `file_edit`,
`process_kill`, `code_execute`, the mail and calendar tools that send or change something
(`mail_send`, `calendar_create`, …) and the `gmail_*` tools (every MCP tool) change
something outside the conversation, so each call waits for your approval
unless a permission rule allows it ([which tools ask
first](./built-in-tools.md#which-tools-ask-first)): `coding-assistant`,
`default-chat`, `presentation-builder` and the sub-agents that carry `bash` or
`file_edit` (`explorer`, `code-analyst`, `verifier`) wait for it, a sub-agent's
question showing in the chat that called it. Answer in the chat or the CLI —
once, for the rest of the session, or no; an approval nobody answers is
rejected after `agent.approval.time-limit` (10 minutes) — or let every such
tool run unasked with `mindconnect.agent.tools.permission-mode=ALLOW`
(`MINDCONNECT_AGENT_TOOLS_PERMISSION_MODE=ALLOW`); a tool entry marked
`needsApproval` keeps asking either way.

## Skills

`coding-assistant`, `default-chat` and the other agents whose file has no `skills` key in
`definition.metadata` may load every [skill](./skills.md) this installation, the user
and the session's project have; the internal helpers carry `"skills": []` (none), and
`presentation-builder` names its one. It costs nothing while there are none: the
`skill` tool is only added to an agent that actually has one to load, and the
prompt's skills section only appears then. The Admin UI and the CLI seed two
skills: `pull-request-review` as an example, so the screen is not empty on a fresh
install, and `pptx-builder` for `presentation-builder`.

## Customizing

Edit any JSON file under `initial-data/agent-definitions/` to change a prompt,
swap the `modelSettings.model`, or adjust the tool list. In the Admin UI you can do
all of this from the agent screens. Add a new file to register a new agent;
reference it from an orchestrator via `run_agent("<name>", "<task>")`.
