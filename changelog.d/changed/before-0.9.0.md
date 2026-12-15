- **agents:** **`ToolEnvironment` names follow the verb rule:** `find(Class)` and
  `findString(key)` answer an `Optional` (were `get` and `getString`), `get(Class)`
  and `getString(key)` throw when the value is missing (were `require` and
  `requireString`).
