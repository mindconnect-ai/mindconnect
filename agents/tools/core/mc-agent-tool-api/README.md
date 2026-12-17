# mc-agent-tool-api

How a tool gets bound: the domain of a tool binding and the ports a tool plugin
implements or asks for. A tool itself is the loop's `Tool` of `mc-agent-loop-api`
(`definition()`, `execute(ToolCall)`), so a plugin tool can answer, ask or hand
the call to agents like any loop tool. Interfaces and values only; the implementation of the
ports is [`mc-agent-tool`](../mc-agent-tool/README.md). A tool plugin that
implements `ToolProvider` depends on this module alone.
Decision: [0004 core/adapter module pairs](../../../../doc/decisions/0004-core-adapter-module-pairs.md).

```
domain    ToolBindingId · ToolCallScope · ToolRequest · ToolSettings
          ConnectionSpec · ConnectionParam · ConnectionTest · ToolConnection
          BoundConnections · Acquisition · FileRoots · WorkspaceEntry
port.in   ToolSettingsService
port.out  ToolProvider · ToolProviderSource · ConnectedTool · ToolRegistry
          ToolRepository · ToolEnvironment · UserToolSource
          ConnectionResolver · ConnectionTester · UserTimeZone
          WorkspaceFiles · WorkspaceProvider · WorkspaceWalker · CommandRunner
          DocumentTextReader
```

`WorkspaceFiles` is where the file tools read and write, `CommandRunner` where
`bash` runs; without a `WorkspaceProvider` in the `ToolEnvironment` the tools
use this machine (`LocalWorkspaceFiles` in `mc-agent-tool`).

A provider names its tools, one or many, and makes one for a `ToolRequest`: an
agent's `ToolBinding` (`mc-agent-loop-api`, the type `AgentDefinition.tools()`
lists) and the `ToolCallScope` of the caller it works for, empty where nobody
calls in particular (a bare loop, a catalog).

Dependencies: `mc-agent-loop-api` (JDK only), `mc-agent-domain`, `mc-common`, `mc-plugin` (`Setting`), `mc-schema`.

`diagrams/spi-tools-classes.puml` draws the classes of both modules.
