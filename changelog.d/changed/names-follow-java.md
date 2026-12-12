- **agents:** **stored and wire names follow the Java names, migrated on start.** A finished turn's
  task state: `turnStatus` → `status`, the outcome's `inputTokens`/`outputTokens` → `usage {…}`.
  Migrations can now also cover data that is no namespace's (the task queue): they run once, in the
  installation's own namespace, before the queue opens.
