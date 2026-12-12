- **agents:** **stored and wire names follow the Java names, migrated on start.** A finished turn's
  task state: `turnStatus` → `status`, the outcome's `inputTokens`/`outputTokens` → `usage {…}`; an inline media source (messages, steering, turn tasks, the API's message JSON):
  `data` → `base64Data`. The REST streams `GET /api/sessions/{id}/stream` and
  `GET /api/transcriptions/{id}/events` resume with `?lastSeq=` (was `afterSeq`), as the chat UI does.
  `DELETE /api/sessions/{id}/files` detaches by `?name=` only (was `?file=`, id or name): a session holds
  one file per name, and a file only named has no id.
  Migrations can now also cover data that is no namespace's (the task queue): they run once, in the
  installation's own namespace, before the queue opens.
- **agents:** **old stored forms are migrated instead of read.** A steering message kept as `text`
  gets its `content`; a turn outcome `WAITING_FOR_TOOLS` becomes `WAITING`, a text-only answer becomes
  `answer`. An `approval_requested` event must say `forSession`.
