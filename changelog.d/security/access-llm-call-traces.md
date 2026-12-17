- **agents:** With the access plugin the `LlmCallTraceRepository` a host gets from `runtime.get(...)` is checked:
  a session's model calls need `READ` on the session, deleting them `DELETE`; others get "not found".
- **agents:** `/api/skills` no longer tells where a user's own `SKILL.md` lies on the server: `directory` is always `null` there.
