- **agents:** With the access plugin the `LlmCallTraceRepository` a host gets from `runtime.get(...)` is checked:
  a session's model calls need `READ` on the session, deleting them `DELETE`; others get "not found".
