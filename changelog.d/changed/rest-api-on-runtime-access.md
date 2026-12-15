- **REST API:** **the runtime checks access for the REST API.** The request filter binds who acts; the
  controllers and their services take no caller and call the runtime, whose access plugin decides, so a
  grant or rule counts over REST as everywhere else (`all=true` lists every session the caller may read).
  A signed-in caller is required once, for every `/api` endpoint. Statuses are unchanged; a 403 on a session
  write now carries the API's JSON error body. `ScopeSupplier.runIn(scope, supplier)` answers a value, and
  `LocalManagementRuntime.scopeSupplier()` answers a `ScopeSupplier`.
