- **agents:** **the REST API answers every list as `{data, hasMore}`** instead of a bare array —
  sessions, messages, interruptions, waiting messages, a session's files, agents, skills, LLM configs and
  providers, memories, files, vector-store templates, stores, indexes, entries and search hits, groups and
  grants. `hasMore` is `false` everywhere until an endpoint pages.
