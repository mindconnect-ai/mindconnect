- **agents:** **the access checks are a plugin**, `AccessPlugin` (`mc-namespace-access`), which `ManagementRuntimeBuilder` installs by default; a host built `.without(AccessPlugin.class)` checks nothing, as 0.8.4 did.
- **admin UI:** **writes of LLM configs, prices, workflows and MCP servers are decided by the access policy
  alone** (`MANAGE`): `GuardedRepositories` and `NamespaceWriteGuard` are gone, so an installation admin may
  change them in a namespace they do not administer.
