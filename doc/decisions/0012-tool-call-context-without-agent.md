# 0012: A tool call's hooks get a ToolCallContext, not a session and an agent

Status: accepted · 2026-12-25

## Context
Access, permission rules, approvals and a company's own hooks sit at
`SessionHook.TOOL_CALL`. Its `ToolInvocation` carries an `AgentContext`, so a tool
is only called with these checks inside a turn. A caller without a conversation,
such as an exported MCP server (0013), would have to go around them or invent an
agent, model included. The hooks read little of it: user, id, directories, bindings.

## Decision
`ToolInvocation` carries a `ToolCallContext` (`mc-agent-session-api`): a `SessionId`, the
`UserId`, the `SessionDirectories`, the `ToolBinding`s, the `ToolResolver` the call's tool
comes from, and an `Optional<AgentContext>`, present in a turn. The id is the key of
what tools keep between calls (processes, MCP connections, a remote workspace); no
stored session has to have it.

- `SessionToolRunner` becomes the service behind an in-port `ToolCallService`; the turn's
  `ToolCallWorker` and every other caller run a tool through it.
- `PermissionRuleSource.rules` takes the `ToolCallContext` in place of the `Session`.
- What takes tools away — the access policy, a rule that denies — is asked over a
  `ToolCallContext` too, by a turn's offer and by any other listing of tools.
  `SessionHook.TOOL_OFFER` stays the turn's: there plugins add tools for a model.

## Consequences
No caller outside a turn runs `ToolRegistry.resolve(…).execute(…)` for a user's request.
A `TOOL_CALL` hook reads user, directories and bindings from the `ToolCallContext`;
what needs the agent or the turn (skills) does nothing where there is none. Hooks and
rule sources of other programs change their signature: a breaking change with a changelog
fragment and a line in the migration page. An approval is remembered for a stored
session only. The change comes in a PR of its own, behaviour in a turn unchanged.
`RuntimeToolInvoker` (workflow steps) and the admin's `ToolTestService` are decided apart.
