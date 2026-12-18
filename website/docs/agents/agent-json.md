---
title: Agent definition JSON
sidebar_position: 12
---

# Agent definition JSON

The format of a file in
[`initial-data/agent-definitions/`](./initial-data.md), one file per agent, and of an agent you
write by hand. It is the form the store keeps a managed agent in: the keys are the names of the
Java records (`ManagedAgent`, `AgentDefinition`, `ToolBinding`), so what an export writes reads
back as it is (`AgentJson`). Enum values are read in any case: the seeds write `status` in lower case
(`active`), an export writes it as the store keeps it (`ACTIVE`). A value that is none of them is
refused with the values there are.

A file without a `definition` object is read as [the earlier flat form](#the-earlier-flat-form).

## Example (trimmed)

```json title="agent-definitions/research-lead.json"
{
  "id": "00000002-0000-0000-0000-000000000025",
  "definition": {
    "name": "research-lead",
    "description": "Research orchestrator. Breaks a question into sub-topics…",
    "instructions": "You are a research lead. …",
    "modelSettings": { "model": "agent-default" },
    "maxRounds": 10,
    "tools": [
      {
        "name": "todo_write",
        "deferred": false,
        "metadata": {
          "toolBindingId": "00000003-0000-0000-0000-000000000253",
          "description": "Replaces the working todo list — use it to publish and update your research plan.",
          "overrides": {}
        }
      }
    ],
    "metadata": {
      "id": "00000002-0000-0000-0000-000000000025",
      "subAgents": ["web-researcher", "verifier"],
      "memory": { "strategy": "compact", "maxConversationRatio": 0.8, "summaryPlacement": "user_message" }
    }
  },
  "group": "assistants",
  "icon": "telescope",
  "welcomeMessage": "Hi! I'm a research lead. Give me a research question…",
  "status": "active"
}
```

## Fields

| Field | Type | Description |
|-------|------|-------------|
| `id` | UUID | Stable identifier. Use a fresh UUID for a new agent; `definition.metadata.id` repeats it. |
| `definition.name` | string | Unique agent name; referenced by `run_agent("<name>", …)`. |
| `definition.description` | string | Short summary shown in lists and to orchestrators. |
| `definition.instructions` | string | The agent's role and instructions. Supports template vars like `{{ current_date }}` ([prompt templates](./prompt-renderer.md)). |
| `definition.modelSettings` | object | `model`: which [LLM config](./llm-config-json.md) to use (e.g. `agent-default`); optional `temperature`, `maxOutputTokens`, `reasoningEffort`, `extra`. |
| `definition.maxRounds` | int | Max tool-loop rounds per turn; 10 when absent. When the cap hits, a note lands in the chat and the agent answers without tools. |
| `definition.tools` | array | The tools this agent may call (see below). The delegation tools and `tool_search` are never listed here — the runtime adds them. |
| `definition.metadata` | object | What a capability reads, under its key — see the table below. |
| `group` | string? | The rubric the admin list files the agent under — the seeds use `assistants`, `sub-agents`, `utilities` and `reviewer`; absent means `general`. `reviewer` is the one group with a meaning: only agents filed there are offered as `reviewers` in the admin UI. |
| `icon` | string? | The icon of the admin list. |
| `welcomeMessage` | string? | Optional greeting shown when a session starts. |
| `status` | enum | `draft`, `active` (usable) or `deprecated`; `active` when absent. |

### `definition.metadata`

| Key | Description |
|-----|-------------|
| `subAgents` | The agents this one may hand work to, by name. Naming any gives it `run_agent`, `run_agents` and `list_agents`; empty or absent, it calls no other agent. |
| `callable` | `false` for agents the runtime calls on its own (title generator, summarizers): no agent is offered them as a sub-agent and `run_agent` refuses them. Absent means `true`. |
| `reviewers` | The agents the answer passes through before the user sees it, in order (e.g. `answer-relevance-checker`). |
| `skills` | Which [skills](./skills.md) the agent may load, by name: absent is every skill, `[]` none (no `skill` tool, nothing about skills in the prompt). |
| `memory` | The working-memory setting — see [Memory](./memory.md#setting-reference). Absent, the agent runs with `compact`. A strategy, pruning or placement there is none of is refused when the file is read. |

### `definition.tools[]`

Each entry grants the agent one tool.

| Field | Description |
|-------|-------------|
| `name` | Tool name, e.g. `web_search`, `file_read`. `run_agent`, `run_agents`, `list_agents` and `tool_search` are dropped when the file is read. |
| `deferred` | `true` keeps the tool out of the prompt until the agent finds it with `tool_search` — for large tool sets like MCP bundles. An agent gets `tool_search` as soon as one tool is deferred, and it finds only the deferred ones. Default `false`. |
| `metadata.toolBindingId` | UUID for this tool binding. |
| `metadata.description` | Shown to the model instead of the tool's own description. |
| `metadata.needsApproval` | `true` requires a human to approve every call before it runs (the turn waits for approval). Default `false`. |
| `metadata.maxResultChars` | The most characters of a result the model is sent. |
| `metadata.overrides` | Per-agent config for the tool, e.g. `{ "baseDir": "/tmp" }`. Which keys a tool accepts is shown in the Admin UI tool catalog. |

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
  "metadata": { "overrides": { "tool": "search_archive",
                               "fixedParameters": { "collection": "invoices" },
                               "requiredParameters": ["year"] } } }
```

`params` and `requiredParams`, the keys from before @mc.version@, are still read. The keys work the
same on every level, also for the tools a session brings of its own (`skill`, the sub-agent tools,
`fetch_tool_result`, …). What happens when a binding names a tool there is not depends on the level
([Capabilities: tool bindings](./capabilities.md#tool-bindings)). Permission rules and remembered
approvals name the tool, never the alias ([who may call a tool](./approvals.md#which-calls-ask)).

## The earlier flat form

A file without `definition` is read in the flat form the seeds had before @mc.version@: its fields
side by side, under the names they had then (`EarlierAgentJson`). Every key below is still read; write
new files in the form above. Files are read as they are and not rewritten; what the stores keep is
brought to the current keys by the [data migrations](./migration-from-0.8.4.md#data-migrations) at the
first start.

| Formerly (flat) | Now |
|-----------------|-----|
| `systemPrompt` | `definition.instructions` |
| `llmConfigName` | `definition.modelSettings.model` |
| `maxIterations` (0 = 10) | `definition.maxRounds` |
| `callableAgents` | `definition.metadata.subAgents` |
| `callableByAgents` | `definition.metadata.callable` |
| `responseReviewers` | `definition.metadata.reviewers` |
| `memoryConfig` (`kind` …) | `definition.metadata.memory` — how each `kind` is read: [Memory](./memory.md#memoryconfig-in-agent-files-of-the-flat-shape) |
| `skills: {"mode": "all"}` / `"none"` / `"specific"` with `names` | `skills` absent / `[]` / the names |
| `name`, `description` | `definition.name`, `definition.description` |
| `tools[].id` | `tools[].metadata.toolBindingId` |
| `tools[].description`, `needsApproval`, `maxResultChars`, `overrides` | the same keys under `tools[].metadata` |
| `tools[].enabled: false` | the tool left out |
| `tools[].agentDefinitionId`, `createdAt`, `updatedAt` | not needed |

`status`, `skills.mode`, `memoryConfig.kind` and `summaryPlacement` are read in any case there too.

:::tip Editing in the UI
You don't have to hand-edit JSON — the [Admin UI → Agents](./admin-ui/agents.md)
section creates, edits, copies and configures all of this. The JSON is the seed
format and what you check into git.
:::
