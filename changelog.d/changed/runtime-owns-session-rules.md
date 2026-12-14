- **agents:** **the runtime checks who may reach a stored file.** The access
  plugin decorates the file store: a user finds and reads their own files and
  those stored for nobody, lists and deletes only their own; the system
  reaches all. Every client gets this, not only the REST API.
- **agents:** **a user's own memory comes from the runtime:**
  `OwnMemoryService` reads and deletes the scope's user's entries only; the
  REST memory endpoints use it.
