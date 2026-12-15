- **agents:** **the REST API answers every list as `{data, hasMore}`** instead of a bare array —
  sessions, messages, interruptions, waiting messages, a session's files, agents, skills, LLM configs and
  providers, memories, files, vector-store templates, stores, indexes, entries and search hits, groups and
  grants. `hasMore` is `false` everywhere until an endpoint pages.
- **agents:** **REST resources are named like the Java verbs.** `GET /api/sessions/{id}/history` is
  `GET /api/sessions/{id}/messages`; `POST /api/sessions/{id}/chat` takes only the JSON body
  `{message, parts?}` (the plain-text body is gone); `POST /api/llm-configs` creates a config (id and version
  are the store's) and `PATCH /api/llm-configs/{id}` changes one by merge patch, as for agents and skills —
  both answer the config as stored, with its version.
- **agents:** **every REST refusal is `{error, code, expectedVersion, storedVersion}`** with a stable `code`
  — no more `{"error": …}` of a single controller, plain-text or empty error bodies. New codes:
  `UNAUTHORIZED` (401), `TOO_LARGE` (413), `NOT_CONFIGURED` (503: vector stores, memory, attachments — the
  memory endpoints answered 404), `FAILED` (500: a failed attach, which answered 200 with `status: "failed"`).
  An unknown vector-store template or index, and a file one may not read attached by id, answer 404.
- **agents:** **SSE keys follow the Java names, enum values are lower snake case on the wire:** `done` and
  `interruption_resolved` carry `status` (was `verdict`), `done` `incompleteReason` (was `reason`), tool frames
  `durationMillis` (was `durationMs`), the session stream `sequence`, `firstBufferedSequence`, `latestSequence`
  (were `seq`, `firstBufferedSeq`, `latestSeq`); `?lastSeq=` is `?lastSequence=`, `?fromSeq=&toSeq=` is
  `?fromSequence=&toSequence=`. Every enum the REST API writes — statuses, `code`, `kind`, `source`, `indexing` … —
  is `needs_approval`, not `NEEDS_APPROVAL`, and is read in either case; stored data keeps its form. A message's
  `type` stays as the session file writes it. The Responses API reports the round cap as `max_rounds`, not
  `max_tool_calls`.
- **agents:** **SSE frames leave out the fields their type does not use** (no more `"callId": null` …) on the
  session, chat, user and transcription streams; a missing field reads as none.
