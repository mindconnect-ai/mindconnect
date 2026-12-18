- **agents:** **typed settings choose where each store keeps its data.** A record with `@SettingPrefix`
  is read with `SettingService` and given in code with `setting(record)` on the runtime builders.
  `persistence.kind` (formerly `persistence`, still read) moves every store, and `persistence.<store>.kind`
  moves one, e.g. `persistence.llm-traces.kind=postgres`. Named data sources (`datasource.<name>.url`,
  module `mc-jdbc-plugin`) are also new, with `postgres.*` still read for the default. Store plugins are
  found through `ServiceLoader`. `store(...)` is gone from the builders: use `setting(PersistenceSetting.of(...))`.
