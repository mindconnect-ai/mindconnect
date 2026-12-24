---
title: Environment variables
sidebar_position: 10
---

# Environment variables

This page lists the environment variables the agents area reads. Most are
referenced from [LLM configs](./llm-configs-reference.md) as `${VAR}` /
`${VAR:default}` placeholders, resolved at use time — see
[how API keys resolve](./admin-ui/llm-configs.md#api-keys).

Set them in your shell before starting the app, e.g.:

```bash
export ANTHROPIC_API_KEY=sk-ant-...
export TAVILY_API_KEY=tvly-...
```

## Your own and your namespace's variables

On a server several people share, a placeholder does not have to come from the
process. A `${VAR}` in an LLM config is looked up in this order, and the first
place that has it answers:

1. **the user's own variables** — set on the profile page (avatar in the header
   → *Your variables*), so everyone can bring their own API key;
2. **the namespace's variables** — set by the namespace's creator on
   *Namespaces & members*, one key for everyone working there;
3. **the process environment** — what the server was started with.

Two rules narrow that:

- **Your own variables reach a config's API key, nothing else.** Its `model`,
  `baseUrl` and `name` resolve from the namespace's variables and the process
  alone. Otherwise anyone could point a shared config — whose key is still the
  installation's — at an endpoint of their own.
- **The default namespace has no variables of its own.** Nobody created it and
  everyone works there, so it belongs to the installation: set its values in the
  server's environment. A namespace you create carries variables for everyone in
  it, and only its creator sets them — the same right as renaming or deleting it.

The same chain feeds the workflow engine's built-in `env` variable: a workflow
run from the admin, from a chat (as a tool) or as a vector-store ingestion reads
`${env.OPENAI_API_KEY}` the same way.

### Variables a tool reads for you

:::note A variable or a connection?
A variable is right when an operator *could* set the value once for everybody —
`TAVILY_API_KEY` is the installation's, and the chain above lets a user
override it. An **account** is not: a mailbox belongs to one person, and a
person may have two. Those are [connections](./admin-ui/index.md#connections)
and live on their own tab, not here.
:::

Some tools need something only you can supply, such as your own key for a
service. Such a tool [reads it per call](./tools-per-user.md#a-value-per-user-read-it-per-call)
through the chain above, so a variable of that name on your profile under
*Your variables* is what it uses. Set no empty variable: it would answer the
lookup and cut off the namespace and the server behind it.

A config that says `${OPENAI_API_KEY}` therefore uses your key when you have
one, the namespace's when it has one, and the server's otherwise; the
`:default` of a placeholder is the last word. Values are stored encrypted with
`MINDCONNECT_ENCRYPTION_SECRET_KEY` and are never shown again once saved — the
tables list names only. Removing a variable lets the next place answer.

Every stored secret — these variables, an LLM config's literal API key, a
connection's credentials, an OAuth client secret, a vector store's password —
is encrypted with AES-GCM under that key, with a random nonce per value: the
same secret stored twice looks different, and a stored value that was changed
is refused rather than decrypted. A stored value reads `enc:v2:…`. Values
written before 0.9.0 read `enc:…` without the `v2:` (AES in ECB mode); they are
still read with the same key, and the server rewrites them in the new form
when it starts — in every namespace; the log says how many records that were.
An earlier version cannot read `enc:v2:` values, so take a backup before the
first start of 0.9.0. Changing the key makes every stored secret unreadable —
there is no key rotation.

### Which server variables a `${VAR}` may read

A config written in the Admin UI — an LLM config, a vector store, a workflow —
is written by whoever may edit it, so its `${VAR}` must not reach every
variable of the server process (`${MINDCONNECT_ENCRYPTION_SECRET_KEY}` would be
one). The user's and the namespace's own variables always resolve; of the
process environment only the names in `mindconnect.environment.allowed-variables`
(`MINDCONNECT_ENVIRONMENT_ALLOWED_VARIABLES`, comma-separated) do. Unset, that is
the names the seed configs use: `OPENAI_API_KEY`, `OPENAI_MODEL`,
`OPENAI_EMBEDDING_MODEL`, `ANTHROPIC_API_KEY`, `CLAUDE_MODEL`,
`CLAUDE_HAIKU_MODEL`, `GEMINI_API_KEY`, `GEMINI_MODEL`, `GEMMA_MODEL`,
`AZURE_OPENAI_API_KEY`, `AZURE_OPENAI_ENDPOINT`, `AZURE_OPENAI_DEPLOYMENT`,
`LM_STUDIO_BASE_URL`, `EMBEDDING_BASE_URL`, `EMBEDDING_MODEL`,
`SPEECH_TO_TEXT_BASE_URL`, `SPEECH_TO_TEXT_MODEL`, `TEXT_TO_SPEECH_BASE_URL`,
`TEXT_TO_SPEECH_MODEL`, `ASSEMBLYAI_API_KEY`, `ASSEMBLYAI_BASE_URL`,
`ASSEMBLYAI_SYNC_BASE_URL`, `ASSEMBLYAI_TTS_BASE_URL`,
`ASSEMBLYAI_SPEECH_TO_TEXT_MODEL`, `ASSEMBLYAI_TEXT_TO_SPEECH_MODEL`. `*` allows every variable,
as before. Any other name reads as not set.

An allowed key is still the installation's: whoever may edit an LLM config can
point it at a base URL of their choosing. Where that matters, give each
namespace its own key as a namespace variable and allow none.

The lookup is pluggable: the gateways take an `EnvVarResolver`, the servers
wire the chain above (`UserEnvVarResolver`, `NamespaceEnvVarResolver`, the
allowed process variables), a library gets the process environment unless it
provides its own to `LlmConfigPlugin` — a vault, say — and any Spring
host may provide one of its own through a `Plugin` bean.

## Core

| Variable | Default | Notes |
|----------|---------|-------|
| `MINDCONNECT_ENCRYPTION_SECRET_KEY` | _(none)_ | **Required.** Property `mindconnect.encryption.secret-key`. Encrypts every stored secret (AES-GCM, see [above](#your-own-and-your-namespaces-variables)). No default on purpose — the two shipped apps (Admin UI, agent server) **fail to start** without it. A host of your own that only uses the starter starts without it and then stores secrets unencrypted; the log warns (`No SecretCipher — …`). Must be **16, 24 or 32 characters** (used directly as an AES key). |
| `MC_PERSISTENCE` | `file` | `file`, `postgres` or `memory` for every store; the apps' yaml binds it to `mindconnect.persistence.kind` (the former key `mindconnect.persistence` is still read) — see [Choosing where data is stored](./persistence/index.md#in-the-shipped-apps). Since 0.3.0. |
| `MC_NAMESPACE` | `local` | The default namespace, see `mindconnect.namespace` below. File data lives under `<base-dir>/<namespace>/`, Postgres rows carry the namespace in their key. |
| `MC_NAMESPACE_ADMINS` | _(empty)_ | Who shapes the default namespace — a comma-separated list of e-mail addresses. **Naming anybody closes it:** from then on being signed in is not the same as being let in, and an account listed in no namespace is turned away at `/no-access` (403 for the API) instead of landing in the default one. Empty keeps it open to every signed-in user, who is an admin of its configuration there but sees only their own sessions, traces, memory and usage, which suits a single-user installation and the dev mode. |
| `MC_NAMESPACE_CREATORS` | _(empty)_ | Who may create namespaces — and so become their admin — in the Admin UI: a comma-separated list of user ids or e-mail addresses (a bare name gets `MC_EMAIL_DOMAIN`), or `*` for every signed-in user; bound to `mindconnect.access.namespace-creators`. Empty: nobody but the installation's admins (`access.installation-admins`, the dev user while sign-in is off); namespaces then come from brands and from whoever runs the installation. Covers the personal namespace offered on sign-in too. Listing and switching namespaces are not affected. See [Permissions](./permissions.md). |
| `MINDCONNECT_ENVIRONMENT_ALLOWED_VARIABLES` | _(the seed names)_ | The process variables a `${VAR}` in a config written in the Admin UI may read, comma-separated; `*` for all — see [above](#which-server-variables-a-var-may-read). |
| `MC_EMAIL_DOMAIN` | `local` | The domain a name without an `@` becomes an address with. Namespaces list their people by e-mail, so an invitation can be written as `david` where every account is `david@company.example`; it is also the address an account gets whose identity provider hands over none (`<user id>@<this domain>`). |
| `MC_TIME_ZONE` | _(the JVM's zone)_ | The installation's time zone, an IANA id such as `Europe/Zurich`: what a user's agents read "16:16" in until that user has a zone of their own — from their browser, the first time it is seen, or their profile page. Independent of the container's `TZ`. |
| `MC_POSTGRES_URL` | `jdbc:postgresql://localhost:5432/mindconnect` | JDBC URL of the default data source, used with `MC_PERSISTENCE=postgres` — see [Postgres](./persistence/postgres.md). |
| `MC_POSTGRES_USER` / `MC_POSTGRES_PASSWORD` | _(empty)_ | Database credentials. |
| `MINDCONNECT_AGENT_TOOLS_PERMISSION_MODE` | `DEFAULT` | What holds for a tool no permission rule decides (`mindconnect.agent.tools.permission-mode`, formerly `…tools.unruled`, still read). `DEFAULT`: a tool that changes something outside the conversation (`bash`, `file_write`, `mail_send`, every MCP tool — [the list](./built-in-tools.md#which-tools-ask-first)) waits for the user's approval, every other runs. `ALLOW` runs every such tool unasked; `ASK` asks for every tool; `DENY` offers none. |
| `MC_UPLOAD_MAX_FILE_SIZE` / `MC_UPLOAD_MAX_REQUEST_SIZE` | `25MB` / `100MB` | Upload limits — one file, and all files of one upload request (the chat's attach dialog sends every selected file in one request). Bound to `spring.servlet.multipart.max-file-size` / `max-request-size`; an upload above either is answered with HTTP 413. The runtime sends a file inline to the model up to 20MB. |

## Runtime configuration (Spring properties)

These are Spring properties; thanks to relaxed binding each one can also be set
as an env var in `SCREAMING_SNAKE` form (e.g. `MINDCONNECT_DATA_BASE_DIR`).

| Property | Default | Notes |
|----------|---------|-------|
| `mindconnect.persistence.kind` | `file` | Where every store keeps its data: `file`, `postgres` or `memory`; formerly `mindconnect.persistence`, still read. `mindconnect.persistence.<store>.kind` and `.datasource` for one store — see [Choosing where data is stored](./persistence/index.md#the-same-as-properties). |
| `mindconnect.migrations.enabled` | `true` | Whether the starter brings every namespace's data up to this version on its first use after start — see [Migrations](./persistence/migrations.md). |
| `mindconnect.namespace` | `local` | The default namespace: the one start-up work runs in, and open to every signed-in user until `mindconnect.namespace-admins` names its admins — the runtime build, the tool warm-up, the seed loaders. A request or task that names none does **not** land here: with the namespace starter the scope is strict and an unbound thread that touches a store fails instead, because on a server that silence is a leak between namespaces. Bound to `MC_NAMESPACE` in the apps' yaml. |
| `mindconnect.namespace-admins` | _(empty)_ | The admins of that namespace, as e-mail addresses; naming anybody closes it (see `MC_NAMESPACE_ADMINS`). |
| `mindconnect.access.namespace-creators` | _(empty)_ | Who may create namespaces; `*` everybody, empty nobody but the installation's admins (see `MC_NAMESPACE_CREATORS`). |
| `mindconnect.access.installation-admins` | _(empty)_; the dev user while sign-in is off | The installation's admins, by user id or e-mail address, comma-separated. |
| `mindconnect.access.admin-writes-foreign-sessions` | `false` | Whether a namespace admin may change another user's session, not only read and delete it. |
| `mindconnect.access.open-default-namespace-overseers` | `false`; `true` while sign-in is off | Whether the users of the open default namespace oversee each other's sessions. |
| `mindconnect.access.token-groups-claim` | _(unset)_ | The claim of a bearer JWT that lists the caller's groups, which then count as access groups — see [Permissions](./permissions.md). |
| `mindconnect.environment.allowed-variables` | _(the seed names)_ | Process variables a `${VAR}` may read; `*` all (see `MINDCONNECT_ENVIRONMENT_ALLOWED_VARIABLES`). |
| `mindconnect.email-domain` | `local` | What a bare name becomes an address with, and the address of an account whose provider gives none. |
| `mindconnect.time-zone` | the JVM's zone | The time zone of a user who has none of their own yet — an IANA id such as `Europe/Zurich`; a user's own comes from their browser or their profile page (see [the user's time zone](./prompt-renderer.md#the-users-time-zone)). A value that is no zone stops the app from starting. Bound to `MC_TIME_ZONE` in the apps' yaml. |
| `mindconnect.datasource.*` | — | `url`, `username`, `password`, `pool-size` (default 10) of the default data source; `mindconnect.datasource.<name>.*` a named one; formerly `mindconnect.postgres.*`, still read — see [Postgres](./persistence/postgres.md#data-sources-and-pools). |
| `mindconnect.data.base-dir` | `data` | Root of the file stores, a folder per namespace; in `postgres` mode only what has no database form — see [On files](./persistence/files.md). |
| `mindconnect.users.home` | `<data.base-dir>/<namespace>/home/{user}` | Each user's directory on the server — a path with `{user}` in it. `{user}` is the user id when it consists of letters, digits, `.`, `-` and `_` and does not start with a dot; any other id is reduced to those characters and gets `+` and a short hash of the id appended (`alice@example.com` → `alice_example.com+…`), so no two users share a directory. A session opened without a working directory works in its own directory under there (`sessions/<id>`), its uploads are put in `sessions/<id>/uploads` for the file tools, and it is the default root a working directory must lie under. Blank means the default, `<data.base-dir>/<namespace>/home/{user}`. |
| `mindconnect.tools.namespace-confined` | `true` in the code. The shipped apps set `false` without a profile (your own machine) and `true` in their `server` profile | A tool's `baseDir` and `code_execute`'s `mountDir` must lie inside `<data.base-dir>/<namespace>`: the Admin UI refuses others on save, and a stored one is ignored with a warning. A call without a working directory (the tool test) works in `<data.base-dir>/<namespace>/tools` instead of `tools.base-dir`. Bound to `MC_TOOLS_NAMESPACE_CONFINED`. |
| `mindconnect.tools.base-dir` | user home | Base directory for `bash` and the file tools when a session has no working directory at all — sessions written before 0.5.2, a runtime without a users' home, tools run outside a session — security-relevant. |
| `mindconnect.tools.working-dir-root` | `users.home` | The root a session's working directory (`workingDirectory` on `POST /api/sessions`, the chat's directory chooser, `/cd` in the CLI) must lie under, and the tree the chat's directory picker shows. With `{user}` in it — `/srv/mindconnect/users/{user}` — every user gets a root of their own, created on first use, and sees nobody else's. The CLI sets `/`; the Admin UI app sets the user's home, or `MC_WORKING_DIR_ROOT` when given. |
| `mindconnect.tools.bash.inherited-variables` | _(empty)_ | `bash` starts with what a command needs of the server's environment — `PATH`, `HOME`, `USER`, `SHELL`, `TMPDIR`, locale (`LANG`, `LC_*`, `TZ`), proxies and the container CLIs' daemon variables — and nothing else, so the model never sees the database password or the provider keys. The names listed here, comma-separated, are passed through too (`GH_TOKEN`). MCP servers started over stdio inherit the same standard set. |
| `mindconnect.tools.web.internal-addresses` | `false` | Whether `web_read` and `web_read_browser` may read loopback, private-network (`10/8`, `172.16/12`, `192.168/16`, `fc00::/7`), link-local (`169.254/16`, such as a cloud's metadata service) and any-local addresses. Off, they read public `http` and `https` pages only and check every redirect; `web_read_browser` never reads `file:`. Turn it on only for an installation whose model may read the internal network. |
| `mindconnect.tools.tavily-api-key` | _(empty)_ | The Tavily API key `web_search` searches with. Bound to `TAVILY_API_KEY` in the apps' yaml. |
| `mindconnect.tools.warm-up-at-start` | `true` | Whether the tools bind their providers when the runtime starts. |
| `mindconnect.mcp.allow-process`, `mindconnect.mcp.allow-docker` | `false` | Whether [MCP servers](./mcp.md) registered as a local process, or as a container, start on this machine — with the rights of the server, so off unless set, with sign-in or without. `MINDCONNECT_MCP_ALLOW_PROCESS`, `MINDCONNECT_MCP_ALLOW_DOCKER`. An `http` server needs neither. |
| `mindconnect.tools.disabled` | — | Tools this installation does not offer at all, comma-separated (`bash,process_kill,process_list`). They leave every catalog and never resolve — an agent definition that names one goes without it, and the Admin UI's tool settings cannot switch it back on. `MC_TOOLS_DISABLED` in the `server` profile. |
| `mindconnect.extensions.disabled` | _(empty)_ | Extensions switched off everywhere, by id, comma-separated — no namespace and no brand can switch them on. `MC_EXTENSIONS_DISABLED` in the `server` profile. |
| `mindconnect.extensions.strict` | `false` | What a problem with the [extensions](./admin-ui/extensions.md) on the classpath means at start: `false` logs it and starts — two manifests with one id, a manifest that cannot be read, a jar that brings tools without a manifest; `true` refuses to start, for an installation that wants nothing on its classpath it has not been told about. `MC_EXTENSIONS_STRICT` in the `server` profile. |
| `mindconnect.sessions.delete-directory` | `false` | Whether deleting a session also deletes its own directory (`sessions/<session-id>` under the user's home) with everything an agent wrote there. Off by default: deleting a chat does not take files with it. A directory the user chose is never deleted. |
| `mindconnect.sessions.retention` | unset: `24h` in memory, kept on files and in Postgres | How long a session tree (a session and the sessions under it) without activity is kept before it is deleted the way a user deletes it, with its messages, traces, todo list and queue records; a tree with a running or waiting turn is kept. `0` keeps every tree. Swept at the start and every hour, per namespace. See [What is kept and what is cleaned up](./persistence/retention.md). |
| `mindconnect.working-dirs.choice` | `true` | Whether a user may choose a chat's directories. `false`: no folder button in the chat, `workingDirectory`/`additionalDirectories` on `POST /api/sessions`, `PUT /api/sessions/{id}/directories` and `GET /api/directories` are refused (`/cd` and `/add-dir` in the CLI too), and every chat works in its own directory under `users.home`. |
| `mindconnect.agent.instructions.user-dir` | `~/.mindconnect` | Where a user's standing instructions live (`AGENTS.md`, `PROMPT.md` or `CLAUDE.md`), read into every session's system prompt beside the project's own file. The default suits a desktop: one person, one home. A server runs as one service account, so put `{user}` in the value and each user gets a directory of their own — `{user}` is filled as in `mindconnect.users.home`, so the two can name the same directory. `off` drops the user scope. |
| `mindconnect.agent.skills.user-dir` | `~/.mindconnect/skills` | Where a user's own [skills](./skills.md) live — `SKILL.md` files they can load in every project, beside the ones this installation stores and the ones a project keeps in `.mindconnect/skills/`. Same shape as the line above: the default suits a desktop, a server puts `{user}` in the value, `off` drops the user scope. `MC_SKILLS_USER_DIR` in the `server` profile. |
| `mindconnect.agent.agents.user-dir` | _(none)_ | The directory of a user's own agents, one `<name>.md` each, offered as sub-agents. A setting of `UserAgentPlugin`, which only a runtime built on a home installs: `home(dir)` sets it to `<home>/agents` (the command-line app, `~/.mindconnect/agents`), `userAgents(dir)` to any directory — see [Coding harness](./coding-harness.md). The Spring starters do not install the plugin, so in the Admin UI and the agent server the property is not read and an operator never sets it. |
| `mindconnect.agent.settings.user-dir` | _(none)_ | The directory of a user's `settings.json` (permission rules, model). A setting of `SettingsFilePlugin`, set the same way: `home(dir)` sets it to the home itself (`~/.mindconnect`), `settingsFiles(dir)` to any directory. Not read by the Spring starters either. |
| `mindconnect.user.id` | app-specific | The user id that owns sessions and data (the CLI ships a hard-coded default). |
| `mindconnect.code-exec.*` | — | Sandbox limits for `code_execute`: `runtime`, `network`, `languages`, `memory`, `cpus`, `timeout-seconds`, `idle-seconds`. `languages` overrides images (`python=python:3.12-slim`); python defaults to `ghcr.io/mindconnect-ai/code-exec-python:latest` with the office libraries. |
| `mindconnect.vector-store.*` | — | The vector stores: `url`, `user`, `password`, `embedding-config` (default `embeddings`); where they live, `mindconnect.persistence.vector-store.kind` (formerly `mindconnect.vector-store.backend`, no longer read) — see [Choosing where data is stored](./persistence/index.md#areas-with-a-switch-of-their-own) and [Knowledge](./knowledge.md). |
| `mindconnect.file-store.persistence` | follows the persistence | Where the uploads go: `file`, `postgres` or a backend registered for the SPI; formerly `mindconnect.file-store.backend` — see [Choosing where data is stored](./persistence/index.md#areas-with-a-switch-of-their-own). |
| `mindconnect.mcp.enabled` | `true` | Whether the MCP starter sets up the MCP gateway — see [MCP servers](./mcp.md#registered-in-the-admin-ui). |
| `mindconnect.mcp.container-runtime` | `auto` | The container runtime `docker` targets start with. |
| `mindconnect.mcp.catalog.*` | — | Suggestions from Docker's MCP catalog: `enabled` (default `false`; `MC_MCP_CATALOG_ENABLED` in the Admin UI's yaml), `url` (empty: Docker's catalog), `ttl` (`6h`), `timeout` (`10s`). |
| `mindconnect.virtual-env.client.*` | — | A virtual environment server the file tools, `bash` and `code_execute` work on instead of this machine (`mc-agent-starter-virtual-env`): `url` (empty: off), `default-template` (`python`), `issuer` (empty: no on-behalf tokens), `audience` (`mc-virtual-env`), `token-lifetime` (`5m`), `token` (a fixed bearer token where no issuer is set), `queue-timeout` (`10m`), `request-timeout` (`60s`), `idle-timeout` (`2h`). `MC_VIRTUAL_ENV_URL`, `MC_VIRTUAL_ENV_TEMPLATE`, `MC_VIRTUAL_ENV_ISSUER` and `MC_VIRTUAL_ENV_TOKEN` in the `server` profile. |
| `mindconnect.voice.*` | — | The voice endpoint — see [Voice](./voice.md). |
| `mindconnect.workflow.agent-call-timeout` | `10m` | How long an agent-call workflow step waits for the agent's answer. |
| `mindconnect.registry.enabled`, `.default-source`, `.cache-ttl`, `.timeout` | — | See [Registry → Configuration](./registry.md#configuration). |
| `mindconnect.registry.allowed-hosts` | `raw.githubusercontent.com` | Hosts a [registry](./registry.md) may be read from, comma-separated; https only, and every redirect is checked too. Add a GitHub Enterprise raw host here before a source may name it. |
| `mindconnect.registry.token-env-vars` | _(empty)_ | Environment variables a registry source may name as its token, comma-separated. Empty: no source may name one. A source saved earlier that names an unlisted variable still reads it, with a warning in the log, until the variable is listed. |
| `mindconnect.responses.default-agent` | `default-chat` | The agent that answers a [Responses API](./rest-api.md) request whose `model` names an LLM config rather than an agent. |
| `mindconnect.responses.fetch.allowed-hosts` | _(empty)_ | Hosts the [Responses API](./rest-api.md) may fetch an `image_url` or `file_url` from although they are not public, comma-separated. Every other host must resolve to public addresses only; loopback, private, link-local and unique-local ones are refused with a 400. |
| `mindconnect.cors.allowed-origins` | _(empty)_ | Origins that may call the REST endpoints from a browser (`/api`, `/chat`, `/v1`), comma-separated: `mindconnect.cors.allowed-origins=https://a.example,https://b.example`, or `MINDCONNECT_CORS_ALLOWED_ORIGINS=https://a.example,https://b.example`. Empty: only pages of the server's own origin; `GET /api/version` answers every origin. A list of origins may also send the session cookie; `*` lets every origin call without credentials. Both server apps. |
| `mindconnect.agent.trace.max-per-session` | `50` | LLM call-trace retention per session. |
| `mindconnect.agent.approval.time-limit` | `10m` | How long a tool approval waits for an answer before the call is rejected as by a user; `0s` rejects at once, a negative value such as `-1s` sets no limit. A question the agent asks with `ask_user` has no limit. |
| `mindconnect.agent.sub-agents.max-depth` | `5` | How deep a chain of sub-agents may go: a call beyond it fails with an error the calling agent reads. |
| `mindconnect.llm.configs.<name>.*` | — | LLM configs of the application, read beside the stored ones and never stored (Spring starter): `provider`, `model`, `api-key`, `base-url`, `type`, `default-temperature`, `max-output-tokens`, `context-window-tokens`, `capabilities`, `additional-params.*`, `fallback-models`, `retry.*`, `rate-limit.max-concurrent-requests`, or `delegates-to` for an alias. A `${VAR}` in them is resolved by the gateway at each call. See the [LLM configuration reference](./llm-configs-reference.md#in-a-spring-boot-application). |
| `mindconnect.llm.default-config` | _(unset)_ | The LLM config a new agent gets when none is chosen (admin UI, REST API, workflow steps); every agent names its config. Unset: the one config of `mindconnect.llm.configs` when there is exactly one, else none, and the config has to be chosen. |
| `mindconnect.agent.stateless.llm-config-name` | _(unset)_ | The LLM config of what the runtime does on its own account — a chat's title, a summary of older turns. Unset, each runs on the model of the agent whose session it is. |
| `mindconnect.task-queue.retention` | `1h` | How long a finished turn's task records (the turn, its tool calls and sub-agents) stay in the queue, in memory, on files and in Postgres alike; the Admin UI's task monitor shows them that long. `0` keeps them forever. Their messages stay with the session. See [What is kept and what is cleaned up](./persistence/retention.md). |
| `mindconnect.task-queue.maintenance-interval` | `20s` | How often the queue renews leases, reclaims dead ones and applies the retention. |
| `mindconnect.task-queue.cancel-grace` | `5s` | How long a stopped turn has to end by itself — keep what the model had said, record how it ended — before the queue interrupts its thread. A tool call is interrupted at once. |
| `mindconnect.task-queue.persistence` | `memory` | Where the turns' task queue keeps its tasks: `memory`, `file` (the Spring CLI's default) or `postgres` (needs `mindconnect.persistence.kind=postgres`); memory unless set, whatever the persistence, on every way the runtime is built; `file` or `postgres` make waiting turns outlive the process; formerly `mindconnect.task-queue.store` — see [Choosing where data is stored](./persistence/index.md#areas-with-a-switch-of-their-own). |
| `mindconnect.task-queue.run-workers` | `true` | Whether this runtime runs turns and tool calls from its queue; `false` only reads and queues. Formerly `mindconnect.agent.task-queue.run-workers`, still read in @mc.version@. |
| `mindconnect.task-queue.node-id` | host and pid | This node's name on a shared store. |
| `mindconnect.task-queue.lease` | `PT30S` | How long a claim on a shared store holds before another node may take the task over. |
| `mindconnect.branding.*` | — | What the Admin UI calls itself: `title`, `document-title`, `logo`, `logo-href`, `favicon`, `theme`, `stylesheets`, `style-picker.*`, `assets-dir`, `switch.*` — see [Branding](./admin-ui/deploying.md#branding-the-app). `MC_BRANDING_TITLE`, `MC_BRANDING_LOGO` and `MC_BRANDING_ASSETS_DIR` in the Admin UI's yaml. |

## Running on a server

The apps' defaults are for one person on their own machine. On a server several
users share, start them with the `server` profile (`--spring.profiles.active=server`,
plus `keycloak` for login). It sets:

- `mindconnect.tools.disabled: bash,process_kill,process_list` — `bash` runs as the
  server's account, with its environment and the whole file system, and nothing
  confines it to a chat's directory; without it there are no background processes to
  list or end. The file and document tools stay: they are confined to the
  chat's directories.
- `mindconnect.working-dirs.choice: false` — nobody points a chat at a directory or
  browses the server; each chat works in its own directory under `users.home`, where
  its uploads are copied for the file and document tools. Deleting the chat removes it only with `mindconnect.sessions.delete-directory=true`, which the profile does not set.
- `mindconnect.tools.working-dir-root` empty, so a user's root is their own home.
- `mindconnect.tools.base-dir: <data.base-dir>/tools` instead of the account's home.
- `mindconnect.tools.namespace-confined: true` — a tool's `baseDir` (and
  `code_execute`'s `mountDir`) stays inside the namespace's `<data.base-dir>/<namespace>`,
  and a call outside any chat works in `<data.base-dir>/<namespace>/tools`, so
  namespaces never share `base-dir`.
- `mindconnect.agent.instructions.user-dir: off` — set a path with `{user}` for one
  `AGENTS.md` per user.
- `mindconnect.agent.skills.user-dir: off` — likewise, a path with `{user}` for one
  skills directory per user. The installation's own skills are unaffected.

Each value can be overridden (`MC_TOOLS_DISABLED`, `MC_WORKING_DIR_ROOT`,
`MC_TOOLS_BASE_DIR`, `MC_TOOLS_NAMESPACE_CONFINED`, `MC_INSTRUCTIONS_USER_DIR`, `MC_SKILLS_USER_DIR`). Uploads need local disk either way:
on several nodes, `users.home` has to be shared storage for the file tools to find
a chat's copy.

## Standalone apps

Two apps beside the Admin UI and the agent server read variables of their own.

The LLM gateway app (`llm/mc-llm-gateway-app`, see
[LLM gateway](./llm-gateway.md#running-it-as-a-separate-server)):

| Variable | Default | Notes |
|----------|---------|-------|
| `MC_LLM_GATEWAY_PORT` | `8095` | The port the app listens on (`server.port`). |
| `MC_LLM_GATEWAY_PERSISTENCE` | `postgres` | Where the LLM configs and prices are kept: `postgres`, `file` (under `mindconnect.data.base-dir`) or `memory`. Bound to `mindconnect.persistence.llm-configs.kind`. |
| `MC_LLM_GATEWAY_DB_URL` | `jdbc:postgresql://localhost:5435/llm_gateway` | JDBC URL of the app's database (`spring.datasource.url`). |
| `MC_LLM_GATEWAY_DB_USER` / `MC_LLM_GATEWAY_DB_PASSWORD` | `postgres` / `gateway` | Database credentials. The defaults fit the container from the app's README; set your own anywhere else. |

| Property | Default | Notes |
|----------|---------|-------|
| `mindconnect.llm.seed-namespace` | `default` | The namespace that gets the three OpenAI configs (`openai-chat`, `openai-embedding`, `openai-transcription`) on start, unless one of that name is there already. Read by the gateway app only. |

The standalone workflow admin app (`workflow/mc-workflow-admin-app`, port 9093) reads
`MC_PERSISTENCE` and `MC_POSTGRES_*` like the other apps, and:

| Property | Default | Notes |
|----------|---------|-------|
| `mindconnect.workflow-admin.user` | `default-user` | The user name shown in the app's header. The app has no sign-in; the name is a label only. |
| `mindconnect.workflow-admin.browse-dir` | `mindconnect.tools.base-dir`, else the user home | The base directory the workflow pages browse files under. The Admin UI's workflow pages read it too. |

## LLM providers

| Variable | Used by | Notes |
|----------|---------|-------|
| `ANTHROPIC_API_KEY` | `claude-default`, `claude-haiku-default` | Anthropic API key |
| `CLAUDE_MODEL` | `claude-default` | Override model id (default `claude-sonnet-4-6`) |
| `CLAUDE_HAIKU_MODEL` | `claude-haiku-default` | Override model id (default `claude-haiku-4-5`) |
| `OPENAI_API_KEY` | `openai-default`, and through the `agent-default` alias every bundled agent | OpenAI API key |
| `OPENAI_MODEL` | `openai-default` | Override model id (default `gpt-6-luna`) |
| `OPENAI_EMBEDDING_MODEL` | `openai-embeddings` | Override the embedding model (default `text-embedding-3-small`; `OPENAI_API_KEY` is the key) |
| `EMBEDDING_BASE_URL` | `embeddings` | Local embedding server (default `http://localhost:1234`, LM Studio) |
| `EMBEDDING_MODEL` | `embeddings` | Override the local embedding model (default `text-embedding-nomic-embed-text-v1.5`) |
| `AZURE_OPENAI_API_KEY` | `azure-openai-default` | Azure OpenAI key |
| `AZURE_OPENAI_ENDPOINT` | `azure-openai-default` | Azure resource endpoint URL |
| `AZURE_OPENAI_DEPLOYMENT` | `azure-openai-default` | Deployment name (default `gpt-4o`) |
| `GEMINI_API_KEY` | `gemini-default` | Google Gemini key |
| `GEMINI_MODEL` | `gemini-default` | Override model id (default `gemini-2.0-flash`) |
| `GEMMA_MODEL` | `gemma-reader` | Override model id (default `google/gemma-4-e4b`) |
| `LM_STUDIO_BASE_URL` | `gemma-reader` | Where LM Studio listens (default `http://localhost:1234`) |
| `SPEECH_TO_TEXT_MODEL` | `speech-to-text` | Override model id (default `whisper-1`) |
| `SPEECH_TO_TEXT_BASE_URL` | `speech-to-text` | Where the transcription endpoint lives (default `https://api.openai.com`) — point it at Groq or a local Whisper server |
| `ASSEMBLYAI_API_KEY` | `assemblyai-speech-to-text`, `assemblyai-voice-speech-to-text`, `assemblyai-text-to-speech` | AssemblyAI key |
| `ASSEMBLYAI_SYNC_BASE_URL` | `assemblyai-voice-speech-to-text` | AssemblyAI's Sync STT API (default `https://sync.assemblyai.com`); `https://sync.eu.assemblyai.com` processes in the EU |
| `ASSEMBLYAI_BASE_URL` | `assemblyai-speech-to-text` | AssemblyAI's API (default `https://api.assemblyai.com`); `https://api.eu.assemblyai.com` processes in the EU |
| `ASSEMBLYAI_SPEECH_TO_TEXT_MODEL` | `assemblyai-speech-to-text` | Override model id (default `assemblyai-stt-3-7`) |
| `ASSEMBLYAI_TTS_BASE_URL` | `assemblyai-text-to-speech` | AssemblyAI's speech API (default `https://tts.us.assemblyai.com`; there is no global host); `https://tts.eu.assemblyai.com` processes in the EU |
| `ASSEMBLYAI_TEXT_TO_SPEECH_MODEL` | `assemblyai-text-to-speech` | Override model id (default `assemblyai-tts-1-1`) |
| `TEXT_TO_SPEECH_MODEL` | `text-to-speech` | Override model id (default `gpt-4o-mini-tts`) |
| `TEXT_TO_SPEECH_BASE_URL` | `text-to-speech` | Where the speech endpoint lives (default `https://api.openai.com`) |

Local providers (`lm-studio-default`, `gemma-reader`, `embeddings`) need **no**
key — they talk to LM Studio at `http://localhost:1234`.

## Tools

| Variable | Used by | Notes |
|----------|---------|-------|
| `TAVILY_API_KEY` | `web_search` | Required for web search tools; the apps' yaml binds it to `mindconnect.tools.tavily-api-key` |

## Authentication (Admin UI / Keycloak)

See [Authentication](./authentication.md) for what the modes mean.

| Variable | Default | Notes |
|----------|---------|-------|
| `MC_AUTH_ENABLED` | `false` | Property `mindconnect.auth.enabled`. `false` (default) runs the Admin UI without Keycloak. Keycloak login is enabled via the **`keycloak` Spring profile** (which sets this itself) — setting the variable alone is not enough. The agent server (`mc-agent-api-app`) has no login and is switched on by this variable alone: every request then needs a bearer token. |
| `MC_DEV_USER` | `mc_user` | Property `mindconnect.auth.dev-user`. Auto-login username used when auth is disabled |
| `MC_SHELL_ENABLED` | `true` | Property `shell.enabled`. The Admin UI runs in the app shell: an app bar with Chat, Agents, LLM configs and Settings, the sign-in page `/shell/sign-in`, "My account" and "People". `false` brings back the Admin UI's own frame and its `/login` page |
| `KC_ISSUER_URI` | `http://localhost:8180/realms/mindconnect` | Property `mindconnect.auth.jwt.issuer-uri`. Keycloak realm issuer — the browser login (only with the `keycloak` profile) and the issuer bearer JWTs on `/api/**` and `/v1/**` are checked against. Agent server: no default; without it only API tokens are accepted. |
| `MC_JWT_AUDIENCES` | _(empty)_ | Property `mindconnect.auth.jwt.audiences`. Comma-separated; when set, a bearer JWT must carry one of these audiences |
| `KC_CLIENT_ID` | `mc-admin-ui` | OIDC client id |
| `KC_CLIENT_SECRET` | _(empty)_ | OIDC client secret, if your client is confidential |

## Keycloak container (`.env.docker`)

These are read by `docker-compose.yml` / `start-keycloak.sh` when bringing
Keycloak up — copy `.env.docker.example` to `.env.docker` and fill them in:

| Variable | Notes |
|----------|-------|
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | Keycloak's database |
| `KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD` | Keycloak admin console login |
| `KC_PASSWORD_MC_USER` | Password seeded for the `mc_user` user |
| `KC_PASSWORD_MC_ADMIN` | Password seeded for the `mc_admin` user |
| `KC_PASSWORD_MC_HR` | Password seeded for the `mc_hr` user |
| `KC_PASSWORD_MC_DEV` | Password seeded for the `mc_dev` user |

See [Admin UI → Keycloak users](./admin-ui/deploying.md#keycloak-users) for the seed
users.

:::tip Keep secrets out of git
Put these in a local, git-ignored file (the repo uses `mc.env` / `.env.docker`,
both ignored) and source it — never commit real keys.
:::
