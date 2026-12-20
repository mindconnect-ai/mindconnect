- **CLI: a project's MCP servers.** `.mindconnect/mcp.json` in a session's working directory names
  servers for the sessions of that project. The file is used only after `/mcp trust`, and waits again
  once it has changed. The home's `mcp.json` is now read before every turn, not only at the start.
