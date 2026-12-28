# 0012: ToolHook.CALL is the hook of every tool call; SessionHook.TOOL_CALL stays the turn's

Status: accepted · 2026-12-28

## Context
Whether a user may use a tool, and a company's own guards, sit at
`SessionHook.TOOL_CALL`, whose `ToolInvocation` carries session, agent and turn. A
caller without a conversation, such as an MCP export (0013), cannot run them. Most
of these hooks read only the call, the user and the directories; one context with an
optional agent would make every hook handle a case it never meets.

## Decision
Two hook points, by level and not by caller.

- `ToolHook.CALL` (`mc-agent-tool-api`) is run around every tool call a user's request
  makes, in a turn or not. Its context is the `ToolCall`, the `ToolBinding` and the
  `ToolCallScope`: user, `SessionId`, directories. The `SessionId` is the key of what
  tools keep between calls; a stored session need not have it. A `before` hook that
  stops the call answers in the tool's place.
- `SessionHook.TOOL_CALL` is unchanged and runs in a turn only, inside `ToolHook.CALL`:
  for what needs the session, the agent or the turn — the approval question, skills,
  the todo list.
- The access check of `ToolAccessHook` moves to `ToolHook.CALL`. What it takes from a
  turn's offer it answers for a user and a tool name too, so a listing of tools
  outside a turn asks the same check.

## Consequences
A guard that must hold whoever calls registers at `ToolHook.CALL`; one that needs the
turn at `SessionHook.TOOL_CALL`. A guard left at the session's hook does not run for
an MCP export: the hooks page and the migration page say so. Nothing breaks: hooks
and `ToolInvocation` keep their signatures, and a turn behaves as before. Whoever
runs a tool for a user's request outside a turn runs `ToolHook.CALL` around it;
workflow steps (`RuntimeToolInvoker`) and the admin's `ToolTestService` move to it in
changes of their own.
