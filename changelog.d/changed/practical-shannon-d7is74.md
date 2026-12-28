- **agents:** **breaking: a `PermissionRuleSource` is asked with the user and the directories, not with a
  session.** `rules(Session)` is now `rules(Optional<UserId> user, SessionDirectories directories)`, so the
  same rules hold for a tool call outside a conversation. A lambda `session -> rules` becomes
  `(user, directories) -> rules`; a source that read the session's working directory reads
  `directories.workingDirectory()`.
