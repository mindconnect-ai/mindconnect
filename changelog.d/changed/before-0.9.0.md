- **agents:** **`ToolEnvironment` names follow the verb rule:** `find(Class)` and
  `findString(key)` answer an `Optional` (were `get` and `getString`), `get(Class)`
  and `getString(key)` throw when the value is missing (were `require` and
  `requireString`).
- **agents:** **`OAuthProviderContribution` is in `mc-credentials-api`**, package
  `ai.mindconnect.credentials.port.out` (was `ai.mindconnect.credentials.oauth` in
  `mc-credentials`), so a module that ships an app registration needs only the API.
