---
title: About this version
description: Which version this documentation describes, and the most important changes since 0.8.4.
---

# About this version

This documentation describes mindconnect 0.9.0. Below are the changes since
0.8.4 that matter most if you use the SDK or run the Admin UI. For the steps
to upgrade, see [Migrating from 0.8.4](./agents/migration-from-0.8.4.md).

## New

- **The runtime is built in levels.** Loop, session, management and Spring
  each have one builder: `AgentLoopBuilder`, `SessionRuntimeBuilder`,
  `DirectorySessionRuntimeBuilder`, `ManagementRuntimeBuilder`, and the Spring
  Boot starters. See [Choose your level](./agents/choose-your-level.md).
- **One dependency per use case.** The BOM `mc-bom` manages every published
  module, and bundles bring what a level needs: `mc-agent-bundle`,
  `mc-agent-management-bundle`, `mc-agent-starter-bundle`, and
  `mc-agent-postgres-bundle` for every store in Postgres without Spring.
- **Turns survive a restart.** With sessions on files and the queue of turns
  on files (or in Postgres with Spring), a new runtime finds a turn that waits
  for an approval and finishes it.
- **`mc`, the runtime as a shell command.** It opens sessions, asks, and
  answers a waiting turn in a later call. See [CLI and `mc`](./agents/cli.md).
- **One access policy decides who may do what.** It covers sessions, agents,
  tools, MCP servers, vector stores, skills, LLM configs and workflows. What a
  user may not read is not found. See [Permissions: who may do what](./agents/permissions.md).
- **Voice conversations.** `/api/voice` is a WebSocket for talking with an
  agent: audio in, the transcript and the answer back, spoken sentence by
  sentence. Spoken output comes from the new LLM config type
  `TEXT_TO_SPEECH`. See [Voice conversations](./agents/voice.md).
- **In the chat**, a message sent while a turn runs is steered into it, and
  agents with the new memory tools remember the user across chats.

## Changed: needs action when upgrading

- **Back up before the first start.** Data migrations take over the earlier
  runtime's agents and sessions, and stored secrets are rewritten in a form
  0.8.4 cannot read.
- **The earlier runtime is gone.** `AgentRuntimeBuilder`, `RuntimeFeature` and
  the `mc-agent-runtime*` modules are removed. Modules and packages follow the
  levels now; the migration page maps old names to new ones.
- **Tools that change things, and every MCP tool, ask for approval by
  default.** Of the permission rules that cover a tool, the strongest holds:
  deny, then ask, then allow. `mindconnect.agent.tools.permission-mode=ALLOW`
  restores the old behaviour.
- **Spring:** `mc-agent-starter-session` replaces `mc-agent-starter-runtime`
  and no longer brings Postgres. Add `mc-agent-starter-postgres`, or take
  `mc-agent-starter-bundle`.
- **Only listed people create namespaces.** Set `MC_NAMESPACE_CREATORS=*` to
  keep self-service.
- **REST and SSE clients need an update.** Shapes, paths and frames changed;
  the new `GET /api/version` answers `{"version": "…", "api": 2}` without
  sign-in, and a server of 0.8.4 or earlier, which has no such endpoint, counts
  as `1`.
- **The runnable jars moved.** The Admin UI's and the CLI's `-exec.jar` are
  assets of the GitHub release; Maven Central has the libraries only.

## Security

- Stored secrets are encrypted with AES-GCM instead of AES in ECB mode.
- `bash` no longer hands the server's environment to the model, and
  `web_read` no longer reads internal addresses.
- A `${VAR}` written in the Admin UI reads only allowed server variables. On a
  server, a tool's `baseDir` must lie inside the namespace's directory.

## Full changelog

All changes are in the
[changelog on GitHub](https://github.com/mindconnect-ai/mindconnect/blob/main/CHANGELOG.md).
Entries not yet released sit as fragments in
[`changelog.d/`](https://github.com/mindconnect-ai/mindconnect/tree/next/changelog.d).
