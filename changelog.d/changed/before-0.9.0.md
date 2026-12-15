- **agents:** **`ToolEnvironment` names follow the verb rule:** `find(Class)` and
  `findString(key)` answer an `Optional` (were `get` and `getString`), `get(Class)`
  and `getString(key)` throw when the value is missing (were `require` and
  `requireString`).
- **agents:** **`OAuthProviderContribution` is in `mc-credentials-api`**, package
  `ai.mindconnect.credentials.port.out` (was `ai.mindconnect.credentials.oauth` in
  `mc-credentials`), so a module that ships an app registration needs only the API.
- **spring:** **a bean is a service of the runtime only where a plugin provides
  it.** The starter's `spring-bean-fallback` plugin, which let a tool find any bean
  of the context, and `HostServiceSource` are gone; list such beans in a
  `SpringServiceBeanPlugin`.
- **agents:** **one name per builder method on every level:**
  `ManagementRuntimeBuilder.skillFiles(dir)` → `skillDirectory(dir)` and
  `userAgents(dir)` → `agentDirectory(dir)`, as on the loop, session and directory
  builders.
- **plugin:** `PluginRegistry.setting(Setting)` is now `getSetting(Setting)`,
  beside `findSetting`: `get` returns the value or throws, `find` an
  `Optional`. `ToolEnvironment.setting(Setting)` is now
  `getSetting(Setting)` as well.
