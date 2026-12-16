- **agents:** **an encryption key of the wrong length stops the start.**
  `mindconnect.encryption.secret-key` is used directly as the AES key, so only
  16, 24 or 32 characters work; another length started without a word and
  failed at the first secret stored. It is now refused at start, saying why.
- **agents:** **`NamespaceDemo` runs again.** It created the agents as anna,
  who may not manage agents in `acme`, and stopped with an
  `AccessDeniedException`; the demo and *Many users* now create them as each
  namespace's system.
- **agents:** **the shortest loop program starts without a warning.** With the
  model configs in memory the LLM builder set `persistence.llm-configs.kind`,
  which no installed plugin reads, and the registry warned about it at start.
- **agents:** **the 0.9.0 data migrations find their tables in a Postgres schema
  other than `public`.** They looked for `mc_namespace`, `mc_session`,
  `mc_managed_agent`, `mc_workflow` and the earlier runtime's tables in
  `public` only. An installation whose connection works in another schema
  (`currentSchema` in the JDBC URL, or a `search_path`) had its own data
  skipped and recorded as migrated, or the run broke off with
  `relation "mc_namespace" does not exist` on every start when `public` held a
  table its own schema did not. They now look where they read.
- **agents:** **the virtual environment settings have keys like every other
  setting:** `virtual-env.client.*`, read below `mindconnect.` as
  `mindconnect.virtual-env.client.*`. Their keys carried `mindconnect.`
  themselves, so a host reading them through the runtime's settings looked for
  `mindconnect.mindconnect.virtual-env.client.*`. The properties and the
  `MC_VIRTUAL_ENV_*` variables are unchanged.
- **agents, workflow:** the bundled apps set `mindconnect.persistence.kind` and
  `mindconnect.datasource.*` instead of the former keys, so they start without
  the warning about them; `MC_PERSISTENCE` and `MC_POSTGRES_*` work as before.
  The workflow admin's own Postgres pool reads `mindconnect.datasource.*` too,
  the former `mindconnect.postgres.*` still with a warning.
- **agents:** deleting a chat frees its virtual environment workspace at once,
  not only after `virtual-env.client.idle-timeout`; deleting a sub-agent's
  session frees nothing, as it works in its chat's. `VirtualEnvWorkspaceProvider`
  is a `SessionCleanup`; its `forget(String)`, which nothing called, is gone.
- **admin UI:** the live stream no longer goes silent at the first task-board
  change on a server ("Connection lost" about a minute after a turn starts,
  badges stuck on "running"): `TaskMonitor.subscribe` delivers in the
  subscriber's scope, as session listeners do. A stream that fails for another
  reason than a gone client is now logged and closed, so the browser reconnects.
- **llm:** a transcription job runs on a server again: it carries the namespace
  it was submitted in and runs there as the system, instead of reading a scope
  its queue thread does not have.
