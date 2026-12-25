# 0013: Tools are served over MCP by a McpExportDefinition, with a workspace and no session

Status: accepted · 2026-12-25

## Context
Mindconnect is to offer its tools as an MCP server. An agent as the bundle brings a
prompt and a model nobody uses; a switch per tool allows one list per namespace, without
aliases or fixed parameters. MCP has no protocol sessions since its revision 2026-07-28,
and most tools need none: some need the user, file tools a directory, `bash` and the
tools of MCP servers an id that is the same at the next call.

## Decision
A `McpExportDefinition` is a definition of the namespace, served at `/mcp/{name}`: id, name,
description, `List<ToolBinding>`, `List<PermissionRule>` and a workspace. It is "export"
because `McpServer` and `McpEndpoint` name the servers we call. It lists tools of the
`ToolRegistry` only; plugin tools (`ask_user`, `run_agent`) and agents are not part of it.

- **Workspace.** `NONE` (default), `PER_USER` or `SHARED`, a directory below the namespace's
  area. The `ToolCallContext`'s id is derived from namespace, export and user, never sent by the
  client. A `ToolProvider` says which tools need a directory; `NONE` refuses them,
  because a call without one works in a directory the whole namespace shares.
- **Access.** The caller is a signed-in user. `USE` on the export opens it, `MANAGE` edits it, and
  each tool is still checked for the user: an export grants no tool.
- **Approval.** Mindconnect decides, never the client: every call goes through `ToolCallService`
  (0012). The export's rules join those of the other sources, so its `allow` loosens no `ask` or
  `deny`. A call that asks is put to the user by MCP elicitation where the client declares
  it; else it fails, saying why. Tool annotations are hints for the client only.

## Consequences
Domain, service and stores are modules under `agents/management/` without Spring or the MCP
SDK; the MCP endpoint lies under `agents/platform/`, its handler shared by Spring and
Quarkus. The handler lists tools per caller, so it does not use the SDK server's fixed list. Two
clients of one user share the `PER_USER` workspace. The first version has no elicitation;
that waits for the MCP SDK 2.x, a change of its own as our MCP client uses it too.
