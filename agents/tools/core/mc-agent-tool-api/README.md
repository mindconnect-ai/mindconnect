# mc-agent-tool-api

What a tool IS: the domain of a tool binding and the ports a tool plugin
implements or asks for. Interfaces and values only; the implementation of the
ports is [`mc-agent-tool`](../mc-agent-tool/README.md). A tool plugin that
implements `ToolFactory` or `MultiToolProvider` depends on this module alone.
Decision: [0004 core/adapter module pairs](../../../../doc/decisions/0004-core-adapter-module-pairs.md).

```
domain    AgentTool · AgentToolId · ToolCallScope · ToolSettings · ToolVariable
          ConnectionSpec · ConnectionParam · ConnectionTest · ToolConnection
          BoundConnections · Acquisition · FileRoots · WorkspaceEntry
port.out  Tool · ToolFactory · MultiToolProvider · ConnectedTool · ToolRegistry
          ToolRepository · ToolAdvisor · ToolEnvironment · UserToolRoster
          Connections · ConnectionTester · TimeZones
          WorkspaceFiles · WorkspaceProvider · WorkspaceWalker · CommandRunner
```

`WorkspaceFiles` is where the file tools read and write, `CommandRunner` where
`bash` runs; without a `WorkspaceProvider` in the `ToolEnvironment` the tools
use this machine (`LocalWorkspaceFiles` in `mc-agent-tool`).

Dependencies: `mc-agent-domain`, `mc-common`, `mc-schema`.

`diagrams/spi-tools-classes.puml` draws the classes of both modules.
