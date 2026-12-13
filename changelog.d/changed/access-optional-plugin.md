- **agents:** **authorization is an optional plugin.** Every single-operation access check now lives in
  `AccessPlugin` (`mc-namespace-access`), which decorates the agent, session, skill, vector store, LLM
  config/price and workflow services in one list; the core registers them unchecked. The builder installs
  the plugin by default; a host built `.without(AccessPlugin.class)` checks nothing. Skill name rules and a
  session's user stay in the core. Members change through `AccessManagement` (`getMembers`, `setMember`,
  `deleteMember`), checked and audited. Upgrade: code that relied on `ManagementPlugin` alone to check
  must install `AccessPlugin` (or `AccessCheck.install(registry)`).
- **admin UI:** **writes of LLM configs, prices, workflows and MCP servers are decided by the access policy
  alone** (`MANAGE`): the extra namespace-admin wrapper (`GuardedRepositories`, `NamespaceWriteGuard`) is
  gone, so an installation admin may now change them in a namespace they do not administer. A new agent's
  access is saved under the name it was stored under.
- **REST API:** **`/api/access` errors answer with the API's JSON error body** instead of plain text.
