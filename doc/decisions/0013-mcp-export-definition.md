# 0013: Tools are served over MCP by a McpExportDefinition: stateless, and the server never asks

Status: accepted · 2026-12-28

## Context
Mindconnect is to offer its tools as an MCP server. MCP has no protocol sessions since
its revision 2026-07-28, and what serves tools over MCP elsewhere (Claude Code, n8n,
Spring AI) keeps no session and asks nobody: the server decides what it offers, the
client asks its user. An approval kept by the server would need a session of its own,
with a lifetime and a memory, for a question most clients cannot show.

## Decision
A `McpExportDefinition` is a definition of the namespace, served at `/api/mcp/{name}`: name,
description, `List<ToolBinding>` and a workspace. "Export", because `McpServer` and
`McpEndpoint` name the servers we call. It lists tools of the `ToolRegistry` only; agents
and plugin tools (`ask_user`, `run_agent`) are not part of it.

- **Stateless.** Every call stands alone; there is no session object and no approval
  memory. The `SessionId` of the call's `ToolCallScope` is derived from namespace, export
  and user, never sent by the client.
- **Workspace.** `NONE` (default), `PER_USER` or `SHARED`, a directory below the namespace's
  area. A tool that works in a directory is refused in an export with `NONE`.
- **Who may.** The caller is a signed-in user. `USE` on the export opens it, `MANAGE` edits
  it, and every tool is still checked for the user (`ToolHook.CALL`, 0012).
- **No question.** What the export lists runs. A tool a permission rule denies or makes
  ask is not listed, and a call such a rule covers is refused. `Tool.needsApproval()`
  becomes the tool's annotation, a hint for the client, which asks its own user.

## Consequences
Whoever puts a tool into an export allows it for every client of its users; the form
says so. `PermissionRuleSource.rules` takes user and directories in place of a `Session`.
The modules lie under `agents/tools/mcp/` without Spring; the protocol is answered there on
parsed JSON, without the MCP SDK, whose server transport is a servlet and lists one set of
tools for all, so a host adds a route only (`agents/platform/`). An export is its own
`AccessResource`, used by every user and managed by who manages the namespace; grants do
not name it. `bash` runs in the foreground only. Asking by MCP elicitation, and agents as
tools that take a handle to go on, are decisions of their own.
