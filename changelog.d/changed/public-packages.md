- **agents:** **Upgrade — a few packages and types are renamed before 1.0.** Packages
  (all under `ai.mindconnect.`): `office.tools` → `agent.tools.mail` (mail tools,
  `OfficeTool`, `Accounts`, `Workspace`) and `agent.tools.calendar` (calendar tools);
  `agent.trace.*` → `agent.plugin.llmtrace.*` (`LlmCallTracePlugin` in
  `agent.plugin.llmtrace`); `mcp.gateway.local.*` → `mcp.gateway.*` (`McpStartPolicy` in
  `mcp.gateway.service`); `agent.skill.*` → `agent.management.skill.*`; the classes of
  `agent.management` itself → `agent.management.service` (`ManagementPlugin` in
  `agent.management.plugin`). Types: `Connections` → `ConnectionResolver`, `UserEmails` →
  `UserEmailResolver`, `TurnContext.events()` → `turnEventListener()`. Plugin names, tool
  names and stored data are unchanged.
