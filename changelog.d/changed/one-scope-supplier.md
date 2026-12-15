- **agents:** **one scope supplier, the runtime's.** `ThreadBoundScopeSupplier` is the only `ScopeSupplier`:
  `ScopeSupplier.withHome(scope|namespace)` (and `local()`) for a library or a local installation, whose home
  acts where nothing is bound, `ScopeSupplier.strict()` for a server. `ScopeSupplier.fixed(…)`,
  `ThreadBoundScopeSupplier.strict()/withFallback(…)` are gone; `ManagementRuntimeBuilder.scope(…)` takes the
  one class, and a Spring application has one supplier bean, the runtime's. A binding now reaches the threads a
  bound thread starts, a library's too. A user's lifecycle listener hears the sessions of the namespace it
  listened in, in its own scope; its channel is gone with its last listener.
