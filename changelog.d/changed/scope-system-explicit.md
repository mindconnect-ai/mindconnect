- **agents:** **acting as the system is said on purpose.** `Scope.system(namespace)` marks the
  system (`Scope.isSystem()`); a scope without a user is no longer the system but nobody, whom
  the access rules let do nothing. `Scope.local()` and `ScopeSupplier.withHome(namespace)` stay the
  system. Queued tasks carry the mark as `system`; a task stored before, without a user, runs as
  the system.
