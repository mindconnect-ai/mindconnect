- **agents:** **the CLI starts the MCP servers of `mcp.json`** in its home (`~/.mindconnect/mcp.json`,
  `MC_HOME`), in the `mcpServers` format other harnesses use: a `command` it starts or a `url` it
  calls, with `${NAME}` taken from the environment. Their tools are offered to the agent and ask
  before they run; `/mcp` lists the servers and their tools.
