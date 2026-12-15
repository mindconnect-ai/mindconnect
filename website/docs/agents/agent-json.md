---
title: Agent definition JSON
sidebar_position: 12
---

# Agent definition JSON

The format of a file in
[`initial-data/agent-definitions/`](./initial-data.md). One file per agent.

This is the earlier flat form, which the seeds are written in. A file with a `definition` object is
read as the stored form instead, the `ManagedAgent` as the stores keep it and an export writes it
(`AgentJson`).

## Example (trimmed)

```json title="agent-definitions/research-lead.json"
{
  "id": "00000002-0000-0000-0000-000000000025",
  "name": "research-lead",
  "description": "Research orchestrator. Breaks a question into sub-topics…",
  "systemPrompt": "You are a research lead. …",
  "welcomeMessage": "Hi! I'm a research lead. Give me a research question…",
  "llmConfigName": "agent-default",
  "maxIterations": 10,
  "status": "ACTIVE",
  "memoryConfig": {
    "kind": "auto_compact",
    "compactAtRatio": 0.8,
    "summaryPlacement": "USER_MESSAGE"
  },
  "responseReviewers": [],
  "callableAgents": ["web-researcher", "verifier"],
  "tools": [
    {
      "id": "00000003-0000-0000-0000-000000000250",
      "agentDefinitionId": "00000002-0000-0000-0000-000000000025",
      "name": "todo_write",
      "description": "Publishes the plan as a checklist.",
      "enabled": true
    }
  ],
  "createdAt": "2025-01-01T00:00:00Z",
  "updatedAt": "2025-01-01T00:00:00Z"
}
```

## Fields

| Field | Type | Description |
|-------|------|-------------|
| `id` | UUID | Stable identifier. Use a fresh UUID for a new agent. |
| `name` | string | Unique agent name; referenced by `run_agent("<name>", …)`. |
| `description` | string | Short summary shown in lists and to orchestrators. |
| `group` | string? | The rubric the admin list files the agent under — the seeds use `assistants`, `sub-agents`, `utilities` and `reviewer`; absent means `general`. `reviewer` is the one group with a meaning: only agents filed there are offered as `responseReviewers` in the admin UI. |
| `systemPrompt` | string | The agent's role and instructions. Supports template vars like `{{ current_date }}`. |
| `icon` | string? | Optional name of the icon the admin UI shows with the agent. |
| `welcomeMessage` | string? | Optional greeting shown when a session starts. |
| `llmConfigName` | string | Which [LLM config](./llm-config-json.md) to use (e.g. `agent-default`). |
| `maxIterations` | int | Max tool-loop rounds per turn (0 means the default of 10). When the cap hits, a note lands in the chat and the agent answers without tools. |
| `status` | enum | `DRAFT`, `ACTIVE` (usable) or `DEPRECATED`. |
| `memoryConfig` | object | Working-memory strategy (see below). |
| `skills` | object? | Optional: `{ "mode": "SPECIFIC", "names": ["weekly-report", …] }` — which [skills](./skills.md) the agent may load. `mode` is `ALL` (the default, also when the field is absent: every skill the installation, the user and the project have), `SPECIFIC` (only `names`) or `NONE` (no `skill` tool, nothing about skills in the prompt). |
| `callableAgents` | array | The agent's sub-agents: the agents this one may hand work to, by name; stored as `subAgents` of the definition. Naming any gives it `run_agent`, `run_agents` and `list_agents`; empty or absent, it calls no other agent. |
| `callableByAgents` | boolean? | `false` for agents the runtime calls on its own (title generator, summarizers): no agent is offered them as a sub-agent and `run_agent` refuses them. Absent means `true`. |
| `responseReviewers` | array | The agents the answer passes through before the user sees it, in order (e.g. `answer-relevance-checker`). Empty for none. The admin UI offers the agents in the `reviewer` group. |
| `tools` | array | The tools this agent may call (see below). The delegation tools and `tool_search` are never listed here — the runtime adds them (see the table below). |
| `createdAt` / `updatedAt` | timestamp | Bookkeeping. |

### `memoryConfig`

Controls how the conversation is kept within the model's context window.

| Field | Description |
|-------|-------------|
| `kind` | One of `none`, `windowed` (the last `windowSize` messages), `summarizing_window`, `auto_compact` (summarize what no longer fits), `full` (keep everything). |
| `compactAtRatio` | For `auto_compact`: the share of the model's context window the history may take (e.g. `0.8`). `summarizing_window` names it `maxConversationRatio`. |
| `summaryPlacement` | Where the summary goes — `USER_MESSAGE` or `SYSTEM_PROMPT` (the default). |

This is the flat shape; how each `kind` is read, and the `memory` setting of
the stored shape, is on the [Memory](./memory.md#setting-reference) page.
`toolResultEviction` becomes `toolResultPruning: after_turn`; other fields are not read. When
`memoryConfig` is omitted the agent runs with the `compact` strategy.

### `tools[]`

Each entry grants the agent one tool.

| Field | Description |
|-------|-------------|
| `id` | UUID for this tool binding. |
| `agentDefinitionId` | The owning agent's `id`. Written in the seeds; not read. |
| `name` | Tool name, e.g. `web_search`, `file_read`. `run_agent`, `run_agents`, `list_agents` and `tool_search` are dropped when the file is read. |
| `description` | Shown to the model; can override the default description. |
| `enabled` | `true` to make the tool callable (the default); an entry with `false` is dropped when the file is read. |
| `overrides` | Optional per-agent config map for the tool, e.g. `{ "baseDir": "/tmp" }`. Which keys a tool accepts is shown in the Admin UI tool catalog. |
| `deferred` | `true` keeps the tool out of the prompt until the agent finds it with `tool_search` — for large tool sets like MCP bundles. An agent gets `tool_search` as soon as one tool is deferred, and it finds only the deferred ones. Default `false`. |
| `needsApproval` | `true` requires a human to approve every call before it runs (the turn waits for approval). Default `false`. |
| `maxResultChars` | Optional. A longer result is handed to the model in [pages](./memory.md#related-how-much-of-a-tool-result-the-model-reads). |

#### A tool under another name, with fixed and required parameters

Three keys of `overrides` let an agent use one tool several ways; the tool itself stays as it is.
`ToolBinding` sets them with `forTool`, `withFixedParameter` and `withRequiredParameter`, and reads
them back with `tool()`, `fixedParameters()` and `requiredParameters()`.

| Key in `overrides` | What the model sees | What the tool gets |
| --- | --- | --- |
| `tool` | the tool under the binding's `name` | the call, under the tool's own name |
| `fixedParameters` | the parameters without these | these values, whatever the model sent |
| `requiredParameters` | these among the required parameters | nothing when a call leaves one out: the model reads that it is required and calls again |

```json
{ "name": "search_invoices",
  "overrides": { "tool": "search_archive",
                 "fixedParameters": { "collection": "invoices" },
                 "requiredParameters": ["year"] } }
```

`params` and `requiredParams`, the keys from before @mc.version@, are still read. The keys work the
same on every level, also for the tools a session brings of its own (`skill`, the sub-agent tools,
`fetch_tool_result`, …). What happens when a binding names a tool there is not depends on the level
([Capabilities: tool bindings](./capabilities.md#tool-bindings)). Permission rules and remembered
approvals name the tool, never the alias ([who may call a tool](./approvals.md#which-calls-ask)).

## The stored form

A file with a `definition` object is the stored `ManagedAgent`. The stores keep an agent this way,
the Admin UI saves it this way, an export writes it, and `POST` and `PATCH /api/agents` take and
answer it ([REST API](./rest-api.md#agents-and-sessions)). A file and the stores spell an enum value
as Java does (`"status": "ACTIVE"`, `"source": "MANAGED"`); over REST it is in lower snake case
(`"active"`, `"managed"`) and read in that spelling alone. The agent above in the stored form:

```json title="research-lead.json"
{
  "id": "00000002-0000-0000-0000-000000000025",
  "definition": {
    "name": "research-lead",
    "description": "Research orchestrator. Breaks a question into sub-topics…",
    "instructions": "You are a research lead. …",
    "modelSettings": { "model": "agent-default", "temperature": null, "maxOutputTokens": null,
                       "reasoningEffort": null, "extra": {} },
    "tools": [
      { "name": "todo_write", "deferred": false,
        "metadata": { "toolBindingId": "00000003-0000-0000-0000-000000000250",
                      "description": "Publishes the plan as a checklist.", "overrides": {} } }
    ],
    "maxRounds": 10,
    "source": "MANAGED",
    "file": null,
    "metadata": {
      "id": "00000002-0000-0000-0000-000000000025",
      "memory": { "strategy": "compact", "maxConversationRatio": 0.8, "summaryPlacement": "user_message" },
      "subAgents": ["web-researcher", "verifier"]
    }
  },
  "group": "assistants",
  "icon": "telescope",
  "welcomeMessage": "Hi! I'm a research lead. Give me a research question…",
  "status": "ACTIVE",
  "createdAt": "2025-01-01T00:00:00Z",
  "updatedAt": "2025-01-01T00:00:00Z",
  "version": 0
}
```

| Field | Type | Description |
|-------|------|-------------|
| `id` | UUID | The agent's id; `null` for an agent not stored yet. |
| `definition` | object | What a session runs on (the rows below). |
| `definition.name` | string | Required. Unique agent name. |
| `definition.description` | string | When to use the agent. Default empty. |
| `definition.instructions` | string | The flat form's `systemPrompt`. Default empty. |
| `definition.modelSettings` | object | `model` is required: the name of an [LLM config](./llm-config-json.md), the flat form's `llmConfigName`. `temperature`, `maxOutputTokens`, `reasoningEffort` (`low`, `medium`, `high`) and `extra` (a map only one provider knows) are optional; `null` sets nothing. |
| `definition.tools` | array | One entry per tool: `name`, `deferred` (default `false`) and `metadata`. `metadata` holds the rest of a flat [`tools[]`](#tools) entry: `toolBindingId` (the flat `id`), `description`, `overrides`, `needsApproval`, `maxResultChars`. An entry with `enabled: false` is not stored. |
| `definition.maxRounds` | int | The flat form's `maxIterations`. A `POST` without it gets 20; a flat file without `maxIterations` is read as 10. |
| `definition.source`, `definition.file` | enum, string? | Where the agent came from. Always `MANAGED` and `null` for a stored agent, whatever the file says. |
| `definition.metadata` | object | What the plugins read (the table below). |
| `group`, `icon`, `welcomeMessage` | string? | As in the flat form; `null` or absent for none. |
| `status` | enum | `DRAFT`, `ACTIVE` or `DEPRECATED`. |
| `createdAt` / `updatedAt` | timestamp? | Set by the store, in ISO-8601. |
| `version` | long | Raised by every save. A `PATCH` names the version it was made from and is refused with `409` when the stored one is newer ([Concurrent edits](./rest-api.md#concurrent-edits)). |

Each key of `definition.metadata` belongs to the plugin that reads it. An agent without the setting
has no key.

| Key | Type | Default | Read by |
|-----|------|---------|---------|
| `id` | string | set by the store | The agent's id again, for tools that keep something per agent (`memory_*`). |
| `memory` | object | the `compact` strategy | `MemoryPlugin`: `strategy`, `maxConversationRatio`, `maxMessages`, `toolResultPruning`, `keepRecentToolResults`, `keepRecentToolTokens`, `summaryPlacement` — see [Memory](./memory.md#setting-reference). The flat form's `memoryConfig`. |
| `maxResultChars` | int | 30,000 | `ToolResultPlugin`: how many characters of one tool result the model is shown at a time — see [Memory](./memory.md#related-how-much-of-a-tool-result-the-model-reads). |
| `reviewers` | string[] | none | `ResponseReviewPlugin`: the flat form's `responseReviewers` — see [Capabilities](./capabilities.md#sub-agents-and-review). |
| `subAgents` | string[] | none | The flat form's `callableAgents` — see [Sub-agents](./sub-agents.md). |
| `skills` | string[] | absent: every skill | The names of the [skills](./skills.md) the agent may load; `[]` is none. The flat form's `{"mode": …}` object is not stored: `ALL` is no key, `NONE` is `[]`, `SPECIFIC` is the names. |
| `callable` | boolean | `true` | `false` keeps other agents from calling this one; the flat form's `callableByAgents`. |
| `voice` | object | none | `speechToText`, `textToSpeech` (names of LLM configs), `greeting` and `answerQuestionByVoice` — see [Voice](./voice.md#per-agent). |
| `uploadIndexing` | string | none | `SEARCH_INDEX` adds files uploaded to the agent's chats to the session's vector store — see [Images and documents](./images-and-documents.md#how-the-agent-learns-about-an-attachment). |

:::tip Editing in the UI
You don't have to hand-edit JSON — the [Admin UI → Agents](./admin-ui/agents.md)
section creates, edits, copies and configures all of this. The JSON is the seed
format and what you check into git.
:::
