---
title: Virtual environment
description: Run the file tools, bash and code_execute in a workspace on a virtual environment server instead of on the server's disk — the starter, its settings, WorkspaceProvider, the tokens, and the Files dialog.
---

# Virtual environment

Needs: [`mc-agent-starter-virtual-env`](./dependencies.md#the-spring-boot-starters) in a Spring Boot
server, or `mc-agent-tools-virtual-env` with `VirtualEnvPlugin` in a host without Spring.

With a virtual environment the tools that touch files or run commands work in a workspace on another
server. Every chat has its own workspace and its own container there. Use it where several users
share one server: `bash` on the server itself runs as the server's account, which is why the
[`server` profile](./environment-variables.md#running-on-a-server) switches it off.

The virtual environment server is not part of this repository. The client (`VirtualEnvClient`) expects
a REST API with these calls, each with `Authorization: Bearer <token>` where a token is set:

| Call | What for |
|------|----------|
| `/v1/workspaces/{template}/{sessionKey}/…` | list, read, write and delete the files of a workspace |
| `PUT /v1/environments` | acquire the environment (the container) of a workspace |
| `GET /v1/environments/{id}?waitSeconds=…` | wait while it is `QUEUED` or `STARTING`, until it is `RUNNING` |
| `POST /v1/environments/{id}/exec` | run a command in it |

## Switching it on

Add the starter and name the server. The starter is not in `mc-agent-starter-bundle`.

```xml
<dependency>
    <groupId>ai.mindconnect</groupId>
    <artifactId>mc-agent-starter-virtual-env</artifactId>
</dependency>
```

```yaml
mindconnect:
  virtual-env:
    client:
      url: http://10.0.0.5:9120
```

With an empty `url` the starter does nothing and the tools stay on this machine. The settings are
those of `VirtualEnvPlugin`, all under `mindconnect.virtual-env.client.`:

| Property | Default | What it decides |
|----------|---------|-----------------|
| `url` | empty: off | The virtual environment server |
| `default-template` | `python` | The template of a tool binding without an `environment` override |
| `issuer` | empty: no on-behalf tokens | The issuer name of the tokens signed per call |
| `audience` | `mc-virtual-env` | The `aud` of those tokens |
| `token-lifetime` | `5m` | How long such a token is valid; at least 30 seconds |
| `token` | empty | One fixed bearer token for every call, where no issuer is set |
| `queue-timeout` | `10m` | How long a command waits for a queued or starting environment |
| `request-timeout` | `60s` | How long a file call may take |
| `idle-timeout` | `2h` | How long the client remembers a workspace nobody uses |

`application-server.yaml` of the Admin UI and of the agent server reads four of them from
`MC_VIRTUAL_ENV_URL`, `MC_VIRTUAL_ENV_TEMPLATE`, `MC_VIRTUAL_ENV_ISSUER` and `MC_VIRTUAL_ENV_TOKEN`.
The same row is on [Environment variables](./environment-variables.md#runtime-configuration-spring-properties).

A host without Spring installs the plugin and sets the same keys:
`.plugin(new VirtualEnvPlugin())` and `.setting(VirtualEnvPlugin.URL, "http://10.0.0.5:9120")`
([Plugins](./plugins.md#settings-a-plugin-declares)).

## What changes for the tools

- **File and document tools** (`file_read`, `file_write`, `file_edit`, `file_list`, `glob`, `grep`
  and the document tools) read and write the workspace. They see it as `/workspace`, the path it has
  in the container, so a path `file_read` shows works in `bash`.
- **`bash`, `process_list`, `process_kill`** run in the chat's container. The `server` profile still
  disables them: set `MC_TOOLS_DISABLED=` (empty) to offer them.
- **`code_execute`** runs in the same container and needs no container runtime on this machine
  ([Built-in tools](./built-in-tools.md#code-execution-mc-agent-tools-code)).
- **The working directory** of the session stays a directory on this machine, and the prompt still
  names it. Where a path, a command or a program names it, the tools read it as `/workspace`.
- **Uploads.** Files under `uploads/` of the local working directory are copied into the workspace
  before a tool works on it, again when their size or time changed. Nothing is copied back.
- **One workspace per chat.** The workspace is keyed by template and root session, so a sub-agent
  works in the files of the chat it serves. An agent's tool binding picks another template with the
  override `{"environment": "office"}`.

## Idle and stopped environments

The client does not stop anything. Stopping idle environments is the server's job. When a command
finds its environment gone (`409` or `404`), the client acquires it again once and runs the command.
A command that waits longer than `queue-timeout` fails with a message that says so.

The client forgets the environment id and the list of copied uploads of a workspace nobody used for
`idle-timeout`, and of a deleted chat's workspace at once (a sub-agent's session works in its chat's
workspace; deleting it forgets nothing). The next call acquires the environment again and copies the uploads once more. Keep
`idle-timeout` below the time the server keeps a workspace.

## Authentication between server and virtual environment

- **On-behalf tokens** (`issuer` set). `OnBehalfTokens` signs a short-lived JWT (RS256) per call:
  `sub` is the user the call runs for (`installation` for a call without a user), the claim
  `namespace` is the current namespace, `iss` and `aud` come from the settings. The key pair is made
  at start and kept in memory only. The starter serves the public key at
  `/.well-known/mc-virtual-env/jwks.json` (`OnBehalfJwksController`); the virtual environment server
  reads it there. The Admin UI and the agent server leave that path open
  ([Authentication](./authentication.md)); an application with its own security configuration has
  to do the same. Several instances behind one issuer name are not supported: each has its own key.
- **A fixed token** (`token` set, no `issuer`). Every call carries the same bearer token, whoever the
  user is. It is for one user or a trusted network. With an `issuer` set, `token` is ignored and the
  log says so.
- **Neither set**: calls carry no token.

## WorkspaceProvider

`WorkspaceProvider` (`mc-agent-tool-api`) decides where a session's files and commands live. It has
two methods: `files(scope, binding)` returns the `WorkspaceFiles` of a call, `commands(scope, binding)`
the `CommandRunner`, or empty when the provider runs no commands. The tool providers ask it per call.
Without one the tools work on this machine.

The starter makes a `VirtualEnvWorkspaceProvider` bean and lists `WorkspaceProvider` as a service of
the runtime (`SpringServiceBeanPlugin`, named `virtual-env-workspace`), so
`runtime.find(WorkspaceProvider.class)` answers it. A `WorkspaceProvider` bean of the application
takes its place: the starter's backs off and the runtime has the application's. This holds only while
`url` is set, since the whole auto-configuration depends on it. Without Spring a plugin provides it:
`registry.provide(WorkspaceProvider.class, () -> …)`.

## The Files dialog of the Admin UI chat

**Files** in the tools of an open chat lists the session's files as a tree (`SessionFileListPage`
over `SessionFileBrowser`). The owner of the session can open a file, download it, download a folder
as a zip (at most 10,000 files and 1 GB), edit a text file of up to 1 MB and delete a file or folder.
A folder lists at most 1000 entries.

- **Without a virtual environment** the tree shows the directories on this machine: the session's
  working directory, its additional directories, and its own directory under the user's home
  (`<home>/sessions/<session-id>`).
- **With one** the dialog asks the runtime for the `WorkspaceProvider` and shows the workspace as the
  single root `/workspace`. `.home` and `.mc` at its top are the environment's own and are left out.
  The local directories are not shown.
