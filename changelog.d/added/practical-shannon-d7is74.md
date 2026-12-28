- **agents:** **`ToolHook.CALL` is a hook point for every tool call, in a turn or outside one.** A hook
  there reads the call, the tool's binding and whose call it is (`ToolExecution`), not the session or
  the turn, and a turn runs it around `SessionHook.TOOL_CALL`. The check that a user may use a tool
  (`ToolAccessHook`) now stands there; hooks at `SessionHook.TOOL_CALL` work as before.
- **agents:** **the service behind an MCP endpoint of our own: `mc-mcp-export-api` and `mc-mcp-export`.** An
  `McpExportDefinition` names tools and a workspace; `McpExportService` lists and calls them for a
  signed-in caller, with no session and no question to the caller. A tool a permission rule denies or
  makes ask is left out.
- **agents:** **mindconnect serves tools over MCP: `POST /api/mcp/{name}`.** With `mc-mcp-export-rest` (in
  the Admin UI app and the API app) an export is an MCP server over streamable HTTP for a caller signed
  in with a bearer token: tools only, no session, protocol revisions 2025-03-26 to 2025-11-25.
- **agents:** **MCP exports are made in the Admin UI and kept as files.** *Settings → Tools → MCP
  Exports* (`mc-mcp-export-admin-ui-service`, `mc-mcp-export-admin-ui-rest`) lists the exports and
  edits one: name, tools, workspace. Who manages the namespace may change an export, every user may
  use it (`AccessResource.McpExport`). The store `mcp-exports` is kept as the installation's
  persistence says: files in `<data>/<namespace>/system/mcp-exports`, or the table `mc_mcp_export`
  (`mc-mcp-export-pg`).
- **agents:** **an MCP export without a workspace serves no tool that works in a directory, and `bash`
  runs in the foreground only.** Saving such an export with a file tool, `bash` or `code_execute` is
  refused with the tools named; `bash` over MCP has no `background` parameter.
- **agents:** **the Quarkus application serves MCP exports too.** `mc-agent-quarkus-mcp-export` adds
  `POST /api/mcp/{name}` and the *MCP Exports* screen; as that application knows no sign-in, every
  caller is the development user.
