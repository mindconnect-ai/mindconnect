- **agents:** **`ToolHook.CALL` is a hook point for every tool call, in a turn or outside one.** A hook
  there reads the call, the tool's binding and whose call it is (`ToolExecution`), not the session or
  the turn, and a turn runs it around `SessionHook.TOOL_CALL`. The check that a user may use a tool
  (`ToolAccessHook`) now stands there; hooks at `SessionHook.TOOL_CALL` work as before.
- **agents:** **the service behind an MCP endpoint of our own: `mc-mcp-export-api` and `mc-mcp-export`.** An
  `McpExportDefinition` names tools and a workspace; `McpExportService` lists and calls them for a
  signed-in caller, with no session and no question to the caller. A tool a permission rule denies or
  makes ask is left out. The endpoint that serves it over MCP is not part of this yet.
