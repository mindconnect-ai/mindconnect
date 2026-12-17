- **agents:** With the access plugin the `LlmCallTraceRepository` a host gets from `runtime.get(...)` is checked:
  a session's model calls need `READ` on the session, deleting them `DELETE`; others get "not found".
- **agents:** `/api/skills` no longer tells where a user's own `SKILL.md` lies on the server: `directory` is always `null` there.
- **access:** the `WorkflowInstanceRepository` the registry hands out is checked as the runs over REST and in the Admin UI were: a user sees and deletes only the runs the policy lets them (`RunCheck` keeps only the start check).
