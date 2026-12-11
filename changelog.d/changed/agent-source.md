- **agents:** **An agent definition says where it came from.** `AgentDefinition.source` is `MANAGED`,
  `USER`, `PROJECT` or `INLINE`, set by the store or the agent directory that supplies it (missing in
  older data, it reads as `INLINE`; a stored agent always reads as `MANAGED`). Only a stored agent now
  runs on its own model without `USE` on that model: an inline, project or user agent named like a
  stored one is asked about its model too.
  A user's or project's agent also names its `file` (`~/…` or relative to the working directory), and the
  Admin UI shows a skill file's location in that form instead of the server's path.
