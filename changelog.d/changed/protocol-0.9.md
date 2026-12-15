- **agents:** **the REST API answers every list as `{data, hasMore}`** instead of a bare array —
  sessions, messages, interruptions, waiting messages, a session's files, agents, skills, LLM configs and
  providers, memories, files, vector-store templates, stores, indexes, entries and search hits, groups and
  grants. `hasMore` is `false` everywhere until an endpoint pages.
- **agents:** **REST resources are named like the Java verbs.** `GET /api/sessions/{id}/history` is
  `GET /api/sessions/{id}/messages`; `POST /api/sessions/{id}/chat` takes only the JSON body
  `{message, parts?}` (the plain-text body is gone); `POST /api/llm-configs` creates a config (id and version
  are the store's) and `PATCH /api/llm-configs/{id}` changes one by merge patch, as for agents and skills —
  both answer the config as stored, with its version.
