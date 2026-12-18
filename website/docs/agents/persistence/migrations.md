---
title: Migrations
description: What a new version needs changed in stored data — how migrations run per namespace, where they are logged, how to switch them off and add one.
---

# Migrations

What a new version needs changed in stored data is a **migration**: a Java class in
`agents/management/mc-agent-migration` that implements `Migration` — an id, the version of
mindconnect it came with, and `migrate()`. It works on files and in Postgres alike. New tables and
columns are not migrations: each Postgres store creates what it misses itself
([Postgres](./postgres.md#setup)).

## How they run

The runner applies the migrations a namespace has not had yet, ordered by version, and logs each
one with that namespace's data: the table `mc_migration` in Postgres,
`<namespace>/system/migrations/<id>.json` on files. The highest version in the log is the version
the namespace's data is at. A migration that fails is not logged, stops the ones after it, and runs
again on the next start, so a migration must leave what it finds done already.

The runtime starter runs them in every namespace the first time it is used after start (all
existing namespaces are used at start), before anything else works there;
`mindconnect.migrations.enabled=false` switches that off. Where the log is kept follows the store
`migrations` (`persistence.migrations.kind`, else `persistence.kind`).

## Adding one

Another module adds a migration by contributing a `Migration` to the plugin registry. It reads the
data as it lies, without depending on classes that may change later, and checks what is done before
it changes anything.

## The migrations that ship

- `earlier-runtime` (0.9.0) takes over what the earlier runtime kept: its agents
  (`mc_agent_definition`, `system/agents/`) become managed agents, its sessions
  (`mc_agent_session`, `sessions/<id>/session.json`) sessions of the runtime with the same ids, and
  each conversation the session's messages, with their ids, places and times, plus its latest
  summary.
- `session-conversations` moves the messages of sessions this runtime kept as conversations before
  sessions had a repository of their own.
- `tools-and-parameters-renamed` (0.9.0) writes the renamed tools (`read_document` → `document_read`,
  `read_document_section` → `document_section_read`, `grep_document` → `document_grep`) wherever a
  namespace names them: the tool bindings and instructions of managed agents and of each session's copy
  of its agent, a session's approved and switched-on tools, a skill's tools, a workflow's tool call
  steps and inline agents, and the tool settings (`system/tool-settings.json`). It renames the parameters
  of 0.9.0 the same way — in a binding's fixed and required parameters, a tool call step's arguments, the
  parameter texts of the tool settings and the fixed parameters of a user tool: `createLinkList` →
  `create_link_list` (`web_read`, `web_read_browser`), `max_results` → `limit` (`web_search`), `top_k` →
  `limit` (`vector_search`), `context_lines` → `context` and `case_sensitive` → `ignore_case`
  (`document_grep`, the value turned round; the parameter text of `case_sensitive` is dropped). The tools
  still read the former names, for agent files on disk and arguments written as text with a `${…}` in a
  value, which the migration leaves.
  `tools-and-parameters-renamed-installation` does the same for the tools users keep (`mc_user_tool`,
  `system/user-tools/`) and for namespace grants on one tool; a grant on a pattern is left as written.
  The messages of a session keep the name a tool was called by, and the setting `tools.disabled` is
  configuration: rename the tools there yourself.

`earlier-runtime` and `session-conversations` read the old data as it lies, without the classes that
wrote it, and leave it where it is.

Ten more, all of 0.9.0, rewrite stored documents to the form this version reads:

- `stored-keys-follow-java-names` renames stored keys to the Java names — in a session's metadata
  (`workingDir` → `workingDirectory`, …), in an agent's metadata (`callableByAgents` → `callable`,
  …) and in tool bindings (`agentToolId` → `toolBindingId`, …).
- `tool-calls-follow-java-names`: in each tool call of a stored message, `name` becomes `toolName`.
- `workflow-steps-by-type-id` rewrites stored workflow definitions so each step names its type by
  its id in `"type"` instead of by its Java class in `"@class"`.
- `memory-window-the-agent-form-wrote` removes the memory setting `{"strategy": "window"}` (that
  key alone) from stored agents and from the agent copies sessions keep; the Admin UI's agent form
  wrote it for an agent without a setting.
- `turn-task-state-follows-java-names`: in a finished turn task's state, `turnStatus` becomes
  `status`, and `inputTokens` and `outputTokens` go into `usage`.
- `inline-media-follows-java-names`: in an inline media source of stored messages and of messages
  waiting to steer, `data` becomes `base64Data`.
- `turn-task-inline-media-follows-java-names`: the same in the messages a turn task carries.
- `steering-text-becomes-content`: a message waiting to steer that kept its words in `text` gets
  them as `content`.
- `turn-task-outcome-current-form`: in a finished turn task's outcome, the status
  `WAITING_FOR_TOOLS` becomes `WAITING` and an answer kept as `text` becomes `answer`.
- `namespace-created-by-and-users` rewrites stored namespaces from `owner` and `members` to
  `createdBy` and `users`.

The three `turn-task-…` migrations work on the task queue, which is the installation's, not a
namespace's: each runs once, before the queue opens.

The full wording of each is in the table on
[Migrating from 0.8.4](../migration-from-0.8.4.md#data-migrations).

The Admin UI's **Initial data updates** section is something else: it reconciles the bundled seed data with
what is stored — see [Admin UI: Initial data updates](../admin-ui/initial-data-updates.md).

## Next

- [Migrating from 0.8.4](../migration-from-0.8.4.md) — the upgrade as a whole.
- [How persistence works](./how-it-works.md).
