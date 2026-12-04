---
title: What is kept and what is cleaned up
sidebar_position: 9
---

# What is kept and what is cleaned up

A runtime that runs for months, or a command started a thousand times over one data directory, must
not grow by every turn. This page lists what the runtime keeps, how long, which setting changes
that, and what happens when the time is up — and, as honestly, what is **not** cleaned up on its own
today.

Durably stored sessions — on files or in Postgres — are never deleted unless a retention is set:
they are the users' data, and an installation with duties to keep or to delete them decides by its
own rules.

## The table

| What | Kept by default | Setting: in code / Spring | When it ends |
| --- | --- | --- | --- |
| **Task-queue records** of a finished turn: the turn, its tool calls, its sub-agents, background work | 1 hour after the turn ended, in memory, on files and in Postgres alike | `InstallationSetting.TASK_QUEUE_RETENTION` / `mindconnect.task-queue.retention`; `0` keeps them forever | The records are forgotten: `TurnService.findTurn(turnId)` returns nothing, the Admin UI's task monitor no longer lists them. The turn's messages stay with the session; the session's status, its open questions, a new turn and a follow-up work as before. |
| **A turn waiting for an approval** | 10 minutes; **7 days in `mc`** | `PermissionPlugin.APPROVAL_TIME_LIMIT` / `mindconnect.agent.approval.time-limit`; `mc`: environment variable `MC_APPROVAL_TIME_LIMIT`; a negative value (`-1s`) sets no limit, `0` rejects at once | The call is rejected, with a result that says nobody answered; the turn goes on and ends. Made again, the same call asks again. `mc` waits long because the next call — a person back the next day, a weekly script — may answer. |
| **A session's line of turns** (the order its turns run in, in the queue's shared state; on files `task-queue/shared-state/session-turns…json`) | As long as the session; only the turn that began last and the turns queued behind it | — | What led to a turn goes when it begins; the rest is forgotten when the session is deleted. |
| **Unfinished turns of a deleted session** | — | — | Cancelled when the session is deleted, with their tool calls and sub-agents, and then forgotten after the task-queue retention. |
| **Sessions and their messages** (with everything kept per session: traces, todo list, queue records, the directory where switched on) | **in memory: 24 hours** without activity; **on files and in Postgres: for good** | `SessionRetentionPlugin.RETENTION` / `mindconnect.sessions.retention`; `0` keeps every session | A session at the top whose whole tree — itself and the sessions under it, a sub-agent's or a fork taken as a child — has had no activity (opened, or a message stored) for longer is deleted the way a user deletes it. A tree with a running turn, or one waiting for an answer, is kept. A session under another is never deleted alone. Swept at the start and every hour, in each namespace. |
| **LLM call traces** | the newest 50 per session, deleted with the session | `LlmCallTracePlugin.MAX_PER_SESSION` / `mindconnect.agent.trace.max-per-session` | The oldest trace of a session goes when a new one comes. |
| **Todo lists** | as long as the session | — | Deleted with the session. |
| **The session's own directory** (`sessions/<id>` under the user's home: its uploads for the file tools, what the agents wrote there) | kept when the session is deleted | Spring: `mindconnect.sessions.delete-directory=true`; in code: contribute a `SessionDirectoryCleanup` as a `SessionCleanup` | Deleted with the session. A directory the user chose is never touched. |

Where a default differs per store, the installation decides it from where it keeps its sessions, as
it installs `SessionRetentionPlugin`: unset, `sessions.retention` is 24 hours for an installation whose
stores are all in memory — `ManagementRuntimeBuilder.store()` called without a store plugin, as the
Spring starter does for `mindconnect.persistence=memory` — and none otherwise: on files, in Postgres,
and with stores a program brings of its own. A value that is set always wins. The task-queue
retention has one default for every store.

The session sweep runs once an hour, so a `sessions.retention` shorter than an hour still deletes
only at the next hourly sweep. A transcription job's result (`POST /api/transcriptions`) is kept in
its task record and goes with it after the task-queue retention: fetch the
transcript within that time.

## Not cleaned up automatically

What follows stays when its session is deleted or ages out; an installation that must not keep it
removes it by its own means.

- **Uploads in the file store** (`file-store.persistence`: `<data.base-dir>/<namespace>/files`, or the
  database): a file attached to a chat is stored by id and is not deleted with the session.
- **The session's vector store** (`session-<session id>`, made when a file is attached or a tool
  writes into it): the instance and its index stay.
- **Directories left empty**, such as a user's home or a namespace's folders under the data
  directory.
- **Sessions of a bare `SessionRuntimeBuilder`**: the session level has no delete, so its sessions in
  memory stay until the process ends; `sessions.retention` needs the management level
  (`ManagementRuntimeBuilder`, the Spring starters), where sessions are deleted.

## Switching it off or on

In Spring, in `application.yaml`:

```yaml
mindconnect:
  task-queue:
    retention: 6h          # 0 keeps finished turns' records forever
  sessions:
    retention: 90d         # 0 keeps sessions; unset: 24h in memory, for good on files and in Postgres
    delete-directory: true # the session's own directory goes with it
  agent:
    approval:
      time-limit: 2d       # -1s: an approval waits until it is answered
```

In code, on `ManagementRuntimeBuilder` (and, but for `sessions.retention`, on `SessionRuntimeBuilder`):

```java
ManagementRuntime runtime = new ManagementRuntimeBuilder()
        .model(config)
        .dataDirectory(Path.of("/var/lib/agents"))
        .setting(InstallationSetting.TASK_QUEUE_RETENTION, Duration.ofHours(6))
        .setting(SessionRetentionPlugin.RETENTION, Duration.ofDays(90))
        .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, Duration.ofDays(2))
        .build();
```

`mc` reads `MC_APPROVAL_TIME_LIMIT` from the environment, written as the setting is (`12h`, `30d`,
`-1s`).
