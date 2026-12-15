---
title: Migrating from 0.8.4
sidebar_label: Upgrading from 0.8.4
description: What changes for a program, a Spring Boot application or a server that ran on mindconnect 0.8.4, and the steps to move to @mc.version@.
---

# Migrating from 0.8.4

@mc.version@ rebuilds the agent runtime as levels — loop, session, management,
Spring — with one builder per level (see [Choose your level](./choose-your-level.md)).
Stored data is taken over automatically at the first start; code that built
the earlier runtime, Maven coordinates, a few packages and a few setting keys
change. This page lists everything that changed between the tag `v0.8.4` and
@mc.version@, in the order you will meet it.

## Minimal steps

1. **Back up** the data directory (`mindconnect.data.base-dir`) or the
   database. The first start rewrites stored secrets in a form 0.8.4 cannot
   read, and runs the data migrations below.
2. Import `mc-bom` and replace your mindconnect dependencies by one bundle
   ([below](#dependencies)); replace removed artifacts by the table.
3. Fix the imports of the [renamed packages](#renamed-packages) and rename your
   own `META-INF/services` files ([below](#serviceloader-files)).
4. Replace `AgentRuntimeBuilder` and `RuntimeFeature`s by the builder of your
   level, or a Spring Boot application's `mc-agent-starter-runtime` by
   `mc-agent-starter-session` (or `mc-agent-starter-bundle`).
5. Decide about approvals: tools that change things now **ask by default**
   ([below](#tools-that-change-things-ask-first)).
6. On a server with several users, check [who may do what](#who-may-do-what)
   and the [new defaults](#new-defaults-on-a-server).
7. Rename the [setting keys](#renamed-setting-keys) (the old ones still work
   in @mc.version@ and log a warning).
8. Update REST and SSE clients for the [changed shapes](#rest-and-sse).
9. Start once, read the log for the migration lines and warnings.

## Dependencies

Import the BOM and add one bundle per use case. A bundle has no code, only
dependencies, so it is declared with `<type>pom</type>`:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-bom</artifactId>
            <version>@mc.version@</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-bundle</artifactId>
        <type>pom</type>
    </dependency>
</dependencies>
```

| You built … with 0.8.4 | Take in @mc.version@ |
|---|---|
| a runtime in plain Java (`AgentRuntimeBuilder`, `mc-agent-runtime-builder`) | `mc-agent-bundle`: `AgentLoopBuilder` or `SessionRuntimeBuilder` |
| an installation with users and namespaces, without Spring | `mc-agent-management-bundle`: `ManagementRuntimeBuilder` |
| a Spring Boot application (`mc-agent-starter-runtime`) | `mc-agent-starter-bundle`, or `mc-agent-starter-session` with the starters you need |
| MCP servers | add `mc-agent-mcp-bundle` (plain Java) or `mc-agent-starter-mcp` (Spring) |

The group id stays `ai.mindconnect`. [Modules](./modules.md) lists what each
bundle brings.

Maven Central has the libraries only. The runnable jars of the Admin UI and the
CLI (`mc-agent-admin-ui-app-<version>-exec.jar`, `mc-agent-cli-<version>-exec.jar`,
each with a `.sha256`) are assets of the GitHub release, no longer on Maven
Central (see [Run the Admin UI](./run-admin-ui.md)); demos and
`mc-workflow-test` are not published.

### Artifacts that are gone, and what replaces them

| 0.8.4 artifact | @mc.version@ |
|---|---|
| `mc-agent-runtime`, `mc-agent-runtime-core` | `mc-agent-session-api`, `mc-agent-session`, `mc-agent-session-taskqueue` (the session level), `mc-agent-loop-api`, `mc-agent-loop` (the loop) |
| `mc-agent-runtime-builder`, `mc-agent-runtime-feature-core` | `mc-agent-session-builder` (`SessionRuntimeBuilder`), `mc-agent-management-builder` (`ManagementRuntimeBuilder`), `mc-agent-loop-builder` (`AgentLoopBuilder`) |
| `mc-agent-runtime-feature-tools` | `mc-agent-plugin-toolregistry` |
| `mc-agent-runtime-feature-taskqueue` | `mc-agent-session-taskqueue` (in memory), `mc-agent-session-taskqueue-file` (on files) |
| `mc-agent-runtime-feature-skills`, `-subagents` | part of `mc-agent-session`; skills and agents from directories in `mc-agent-session-directory`, the builder over a home and a project directory in `mc-agent-session-directory-builder` (`DirectorySessionRuntimeBuilder`) |
| `mc-agent-runtime-feature-file-upload` | `mc-agent-plugin-filestore` |
| `mc-agent-runtime-feature-namespace` | none: hand a `ScopeSupplier` to the builder (`ManagementRuntimeBuilder.scope(…)`) |
| `mc-agent-runtime-feature-workflows`, `-transcription` | wired by the Spring starters (`mc-agent-starter-workflow`, the REST API) |
| `mc-agent-memory-strategies` | `mc-agent-plugins-standard` (`MemoryPlugin`) |
| `mc-agent-runtime-pg` | `mc-agent-session-pg`, `mc-agent-management-pg` |
| `mc-agent-starter-runtime` | `mc-agent-starter-session` |
| `mc-agent-protocol-mc-runtime` | `mc-agent-protocol-runtime` |
| `mc-agent-tools` | `mc-agent-tools-builtin` |
| `mc-agent-tool-spi` | `mc-agent-tool-api` (ports), `mc-agent-tool` (registries) |
| `mc-message-repository-core`, `mc-message-repository`, `mc-message-repository-pg` | `mc-conversation-api`, `mc-conversation`, `mc-conversation-pg` (plus `mc-conversation-file`) |
| `mc-llm-gateway-core` | `mc-llm-model-api` (models, messages), `mc-llm-gateway-api` (gateways), `mc-llm-management-api` (`LlmConfig`, repositories) |
| `mc-llm-gateway-pg` | `mc-llm-management-pg` |
| `mc-mcp-gateway-core`, `mc-mcp-gateway-local` | `mc-mcp-gateway-api`, `mc-mcp-gateway` (Spring wiring: `mc-agent-starter-mcp`) |
| `mc-user-core`, `mc-namespace-core`, `mc-extension-core`, `mc-agent-registry-core` | `mc-user-api`, `mc-namespace-api`, `mc-extension-api`, `mc-agent-registry-api` |
| `mc-file-store-core` | `mc-file-store-api` |
| `mc-mail-core`, `mc-calendar-core` | `mc-mail-api`, `mc-calendar-api` |
| `mc-vector-store-tools` | `mc-agent-tools-vector` (the tools), with `mc-vector-store-file` or `mc-vector-store-pgvector` (each brings `mc-vector-store` and `mc-vector-store-api`) |
| `mc-agent-simple-demo` | the demos under `agents/demo/` (`mc-agent-loop-demo`, `mc-agent-session-demo`, `mc-agent-directory-demo`, `mc-agent-management-demo`, …), in the repository; demos are not published |

Modules that kept their artifact id but moved folder (for `mvn -f` paths):
the Spring modules are under `agents/platform/spring/<artifactId>/`, the
LLM modules under `llm/`, users, namespaces, credentials, extensions and the
registry under `agents/management/`, the tools under `agents/tools/`.

New artifacts with no 0.8.4 counterpart: the bundles (`mc-agent-bundle`,
`mc-agent-management-bundle`, `mc-agent-mcp-bundle`, `mc-agent-starter-bundle`),
the BOM `mc-bom`, the `mc` command (`mc-agent-command-app`) and the turns'
task queue on files (`mc-agent-session-taskqueue-file` over `mc-task-queue-file`).

Spring wiring that moved into starters of its own: the registry
(`mc-agent-starter-registry`), extensions (`mc-agent-starter-extension`), the
MCP gateway (`mc-agent-starter-mcp`) and the virtual environment
(`mc-agent-starter-virtual-env`). `mc-agent-starter-session` no longer brings
Postgres, Pebble or JTokkit: add `mc-agent-starter-postgres` for
`mindconnect.persistence.kind=postgres`, `mc-agent-loop-pebble` and
`mc-agent-plugin-jtokkit` where you used them — or take
`mc-agent-starter-bundle`, which brings Pebble and JTokkit.

## Renamed packages

The types most programs name:

| Type | 0.8.4 | @mc.version@ |
|---|---|---|
| `AgentDefinition` | `ai.mindconnect.agent.runtime.domain` | `ai.mindconnect.agent.loop.domain` |
| `AgentRuntimeBuilder` | `ai.mindconnect.agent.builder` | gone: `ai.mindconnect.agent.session.builder.SessionRuntimeBuilder`, `ai.mindconnect.agent.loop.builder.AgentLoopBuilder`, `ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder` |
| `AgentRuntime` | `ai.mindconnect.agent.runtime.port.in` | gone: `ai.mindconnect.agent.session.port.in.SessionRuntime`, a container: `openSession(spec)` hands out a `SessionHandle` to ask and answer in one session; by id, sessions are opened and read through its `SessionService`, turns run and answered through its `TurnService` ([containers and services](./architecture.md#containers-and-services)) |
| `RuntimeFeature` | `ai.mindconnect.agent.runtime.feature` | gone: `ai.mindconnect.plugin.Plugin` |
| `LlmConfig` | `ai.mindconnect.llm.domain` | `ai.mindconnect.llm.management.domain` |
| `LlmProvider` | `ai.mindconnect.llm.domain` | `LlmModelProvider` / `StandardLlmModelProvider` in `ai.mindconnect.llm.management.domain` |
| `LlmGateway` | `ai.mindconnect.llm.port.out` | `LlmChatModel` in `ai.mindconnect.llm.model.port.out` (a provider connection); the gateway a caller holds is `LlmChatGateway` |
| `Tool` (plugin tool) | `ai.mindconnect.agent.tool` | the loop's `ai.mindconnect.agent.loop.port.out.Tool` |
| `ToolFactory`, `MultiToolProvider` | `ai.mindconnect.agent.tool` | `ai.mindconnect.agent.tool.port.out` |
| `AgentTool` | `ai.mindconnect.agent.tool` | `ToolBinding` in `ai.mindconnect.agent.loop.domain` |
| `ToolCallScope` | `ai.mindconnect.agent.tool` | `ai.mindconnect.agent.tool.domain`; `Optional` for what may be absent, `Path` for the directories, one `SessionDirectories` (`directories()`) |
| `VectorStores`, `VectorStore` | `ai.mindconnect.vectorstore.tools` | `VectorStoreService` (`get`, `getOrCreate(name, VectorStoreSpec)`) and the handle `VectorStore` in `ai.mindconnect.vectorstore.port.in` (`mc-vector-store-api`), from `runtime.get(VectorStoreService.class)` |
| `UserToolService` | `ai.mindconnect.user.service` (a class; `of(UserId)`) | an interface in `ai.mindconnect.user.port.in` (`mc-user-api`): `getUserTools(UserId)`, `findUserTool(UserId, UserToolId)`, `create(user, NewUserTool.of(name)…)`, `update(user, id, UserToolChange.of(tool)…)`; from `ManagementRuntime.userToolService()`, the scope user's own from `in(scope).ownToolService()` |
| `Namespace`, `ScopeSupplier` | `ai.mindconnect.agent` | `ai.mindconnect.agent.scope` |
| `SessionId`, `UserId`, `AgentId` | `ai.mindconnect.agent` | unchanged |
| `FileStore`, `FileStoreBackend` | `ai.mindconnect.filestore` | `ai.mindconnect.filestore.port.out` |
| `McpGateway` | `ai.mindconnect.mcp.gateway` | `ai.mindconnect.mcp.gateway.port.in` |
| `MailProvider` | `ai.mindconnect.mail` | `ai.mindconnect.mail.port.out` |
| `CalendarProvider` | `ai.mindconnect.calendar` | `ai.mindconnect.calendar.port.out` |
| `MessageRepository` | `ai.mindconnect.message.port.out` | gone: the conversation area, `ai.mindconnect.conversation` |
| `MailTools`, `MailToolProvider`, `OfficeTool`, `Accounts` | `ai.mindconnect.office.tools` | `ai.mindconnect.agent.tools.mail` |
| `CalendarTools`, `CalendarToolProvider` | `ai.mindconnect.office.tools` | `ai.mindconnect.agent.tools.calendar` |
| `LocalMcpGateway`, `LocalMcpRegistryAdmin`, `McpStartPolicy` | `ai.mindconnect.mcp.gateway.local` | `ai.mindconnect.mcp.gateway.service` |
| `Skill`, `SkillRepository` | `ai.mindconnect.agent.runtime.skill` | `ai.mindconnect.agent.management.skill.domain`, `….skill.port.out` |
| `LlmCallTrace` | `ai.mindconnect.agent.runtime.domain` | `ai.mindconnect.agent.plugin.llmtrace.domain` |
| `TokenCounter` | `ai.mindconnect.agent.runtime.port.out` | `ai.mindconnect.agent.session.port.out` |
| `DefaultChunker`, `DirectIngestion` | `ai.mindconnect.vectorstore.tools` | `ai.mindconnect.vectorstore.service` (`mc-vector-store`) |
| `AtomicFiles`, `McEnv` | `ai.mindconnect.common.util` | `ai.mindconnect.common.file`, `ai.mindconnect.common.env` |
| `EncryptionHelper` | `ai.mindconnect.common.util.encryption` | `SecretCipher` in `ai.mindconnect.common.crypto` |
| `SharedLockStore` | `ai.mindconnect.taskqueue` (`mc-task-queue`) | `ai.mindconnect.sharedlock` (`mc-shared-lock`) |
| `WorkflowMutator.StepLocation` | `container()` | `siblings()` |

A tool factory changes its signature: `Tool create(AgentTool, ToolCallScope)`
is `Tool create(ToolBinding binding, Optional<ToolCallScope> caller)`, and
`MultiToolProvider.create(String, AgentTool, ToolCallScope)` is
`create(String, ToolBinding, Optional<ToolCallScope>)`. What the factory read
of the `AgentTool` it reads of the binding (`overrides()`, `description()` as
`Optional`, `needsApproval()`, `maxResultChars()` as `OptionalInt`). An
extension jar with tools is rebuilt against `mc-agent-tool-api`.

`LlmConfig` is written with `LlmConfig.of(name, provider, model)` and its
`with…` methods; the static factories `claude(…)`, `lmStudio(…)`, `ollama(…)`,
`mistral(…)`, `azureOpenAi(…)`, `deepSeek(…)`, `together(…)`,
`openRouter(…)` and the others are gone. Stored configs read unchanged.

Chunking: the static `DefaultChunker.chunk(text[, maxTokens, overlapTokens])` is
`DefaultChunker.of(counter).withMaxTokens(…).withOverlapTokens(…).chunk(text)`,
with `TokenCounter.ESTIMATE` for the count 0.8.4 used (four characters a token).
The static `DirectIngestion.ingest(…)` is called on `DirectIngestion.of(chunker)`.
`vector_ingest_file` counts with the runtime's `TokenCounter`, and a file is
embedded once: a later ingest skips it unless the chunker changed. 0.8.4 embedded
it at every ingest.

## ServiceLoader files

Rename a service file of your own:

| 0.8.4 `META-INF/services/…` | @mc.version@ `META-INF/services/…` |
|---|---|
| `ai.mindconnect.agent.runtime.feature.RuntimeFeature` | `ai.mindconnect.plugin.Plugin` (implement `Plugin`) |
| `ai.mindconnect.agent.tool.ToolFactory` | `ai.mindconnect.agent.tool.port.out.ToolFactory` |
| `ai.mindconnect.agent.tool.MultiToolProvider` | `ai.mindconnect.agent.tool.port.out.MultiToolProvider` |
| `ai.mindconnect.filestore.FileStoreBackend` | `ai.mindconnect.filestore.port.out.FileStoreBackend` |
| `ai.mindconnect.mail.MailProvider` | `ai.mindconnect.mail.port.out.MailProvider` |
| `ai.mindconnect.calendar.CalendarProvider` | `ai.mindconnect.calendar.port.out.CalendarProvider` |
| `ai.mindconnect.vectorstore.VectorStoreBackend` | gone: a vector store keeps its chunks in an index (Admin UI, *Indexes* tab) |
| `com.fasterxml.jackson.databind.Module` (read by the runtime) | no longer read: a plugin calls `registry.contribute(Module.class, …)` |

The workflow SPIs (`WorkflowConfigurer`, `DslStepBuilder`, `AdminStepPlugin`)
are unchanged. New: `ai.mindconnect.agent.tool.port.out.DocumentTextReader`, and
`ai.mindconnect.workflow.domain.StepData` for an own workflow step type: list its
data class there, and override `getType()` with a fixed id, so a stored workflow
names the step by that id instead of by its class name (see
[Custom steps](../workflow/custom-steps.md#as-json)).

In a Spring Boot application an extension's `Plugin` may also be a bean; an
own `ObjectMapper` bean becomes a `JsonMapperCustomizer` bean
(`mc-jackson-plugin`), since the runtime's mapper is the application's.

The runtime's services are no Spring beans. The starter's beans are
`LocalManagementRuntime` (also injected as `ManagementRuntime`),
`ThreadBoundScopeSupplier` and `PluginRegistry`, beside `ObjectMapper`,
`JsonMapperFactory` and, under Postgres, the data source `mindconnectDataSource`.
Inject the runtime and call its getter or `runtime.get(X.class)` /
`runtime.find(X.class)`. The other way round, a service of your own reaches the
runtime through a `Plugin` bean that provides it, or through a
`SpringServiceBeanPlugin(name, context, types...)` bean that lists the bean
types; a bean of the service's type alone is not picked up
(see [Spring Boot](./spring-starter.md) and [Plugins](./plugins.md)).

## Tools that change things ask first

A tool that changes something outside the conversation says so
(`Tool.needsApproval()`), and where no permission rule covers it, the turn
stops for an approval. Asking by default: `bash`, `file_write`, `file_edit`,
`document_write`, `process_kill`, `code_execute` (local and remote), the mail
tools that send, move, delete or mark read, the calendar tools that create,
update or delete, `vector_upsert`, `vector_ingest_file`, `vector_delete_file`,
every workflow tool and every MCP tool. In 0.8.4 they ran unasked.

An approval nobody answers is rejected after `mindconnect.agent.approval.time-limit`
(default `10m`; `0s` rejects at once, a negative value such as `-1s` waits for good).

To keep the old behaviour:

| Where | Setting |
|---|---|
| Spring Boot | `mindconnect.agent.tools.permission-mode=ALLOW` (environment `MINDCONNECT_AGENT_TOOLS_PERMISSION_MODE=ALLOW`) |
| a builder | `.permissionMode(PermissionMode.ALLOW)` |
| one tool | `.permissionRule(PermissionRule.allow("bash"))`, or `"permissions": {"allow": ["bash"]}` in a `settings.json` |

`agent.tools.permission-mode` (formerly `agent.tools.unruled`, still read) takes
`DEFAULT`, `ALLOW`, `ASK` or `DENY`; `DEFAULT` asks for a tool that changes things
and runs every other.

**Permissions.** Three effects: deny before ask before allow, whatever the order
or source of the rules; `allow("*")` beside `deny("bash")` denies `bash`. An `ask`
rule asks at every call (`askEveryTime` is gone; a settings file's `askEveryTime`
list is read as `ask`). A rule names a tool, never an alias. "Allow for this
session" (`approveForSession`, formerly `approveAlways`) is remembered for the
session everywhere, also in the directory runtime, which no longer writes it into
`settings.json`. The whole decision: [who may call a tool](./approvals.md#which-calls-ask).

## Who may do what

One access policy now decides who may read, use, change or manage sessions,
agents, tools, stores, skills, LLM configs, workflows and MCP servers. 0.8.4
checked a session's owner in the REST API and the namespace role in the Admin
UI; its Java services checked nothing. The rules, groups and settings:
[Permissions](./permissions.md#the-default-rules).

- **The levels.** `READ` to see a thing, `USE` to chat with an agent, search a
  store or have a tool called, `WRITE` to change a session or write into a
  store, `DELETE`, and `MANAGE` to create, change and delete agents, tools,
  stores, skills, LLM configs, workflows and MCP servers. Every user of a
  namespace has `READ` and `USE` on its configuration; `MANAGE` is for the
  namespace's admins and for every user of the open default namespace.
- **In Java.** `ManagementRuntimeBuilder` installs the checks by default
  (`AccessPlugin`, `mc-namespace-access`): the services of a `ManagementRuntime`
  answer for the user of the scope. What that user may not read is not found;
  what they may read but not do throws `AccessDeniedException`. Code that works
  for the whole namespace runs as the system: `ScopeSupplier.runAsSystem(…)`,
  `callAsSystem(…)` or `runIn(Scope.system(namespace), …)`.
  `ScopeSupplier.fixed(…)` is gone: `withHome(…)`, `local()` or `strict()`.
  The checks are an optional plugin: `.without(AccessPlugin.class)` checks
  nothing, as in 0.8.4, and `SessionRuntimeBuilder` and `AgentLoopBuilder` never
  install it.
- **Over REST.** Another user's session still answers 404. New: a namespace
  admin reads and deletes the other users' sessions, lists them with
  `GET /api/sessions?all=true`, and gets 403 on a chat, steer or cancel
  in them unless `mindconnect.access.admin-writes-foreign-sessions=true`. An
  agent, skill, LLM config, workflow or store the caller may not read answers
  404, one they may read but not change 403
  ([where the REST API asks](./permissions.md#spring)).
- **MCP servers that run on the host** (`PROCESS`, `DOCKER`) are registered
  only by the installation's admins: `mindconnect.access.installation-admins`,
  user ids or e-mail addresses, comma-separated, empty by default. With sign-in
  off the dev user is one.

### New defaults on a server

| What | @mc.version@ | To get the 0.8.4 behaviour |
|---|---|---|
| Creating a namespace in the Admin UI | only the installation's admins ([who may create a namespace](./admin-ui/deploying.md#who-may-create-a-namespace)) | `MC_NAMESPACE_CREATORS=*` (`mindconnect.access.namespace-creators`), or list user ids or addresses |
| A `${VAR}` in a config or workflow written in the Admin UI | reads the user's and the namespace's variables, and of the server's only the names the seed configs use ([the list](./environment-variables.md#which-server-variables-a-var-may-read)) | `MINDCONNECT_ENVIRONMENT_ALLOWED_VARIABLES`: more names, comma-separated, or `*` |
| A tool a user added to their own chats | stays out unless it only reads (`web_search`, `file_read`, `mail_read`, …) or an admin ticks **Users may add** in its settings ([tools per user](./tools-per-user.md#a-tool-switched-on-for-one-user)) | tick **Users may add** for the tool |
| A tool's `baseDir` (`mindconnect.tools.namespace-confined`, default `true` in the code; the shipped apps set it to `false` without a profile, for your own machine, and to `true` in their `server` profile) | must lie inside `<data.base-dir>/<namespace>/`; one elsewhere is ignored with a warning | move the files there, or `MC_TOOLS_NAMESPACE_CONFINED=false` |
| An extension's route outside `/admin/<id>/`, `/ext/<id>/` and `/api/<id>/`, such as `/api/jobs/**` | ignored and reported on the Extensions page; an extension's REST API moves to `/api/<id>/…` ([route homes](./extensions.md#route-homes)) | none |

## Renamed setting keys

The old key is still read in @mc.version@ where the new one is not set, an old value
is read as its new one, and the log says once which key and value to use — except
`mindconnect.vector-store.backend`, which is no longer read: set its new key.

| 0.8.4 | @mc.version@ |
|---|---|
| `mindconnect.persistence` = `file` \| `postgres` | `mindconnect.persistence.kind` = `file` \| `postgres` \| `memory` (default `file`) |
| `mindconnect.postgres.url`, `.username`, `.password`, `.pool-size` | `mindconnect.datasource.url`, `.username`, `.password`, `.pool-size` |
| `mindconnect.task-queue.store` = `memory` \| `jdbc` | `mindconnect.task-queue.persistence` = `memory` \| `file` \| `postgres` (default `memory`) |
| `mindconnect.file-store.backend` = `filesystem` \| … | `mindconnect.file-store.persistence` = `file` \| `postgres` \| a registered backend (unset: `postgres` under Postgres persistence, else `file`) |
| `mindconnect.vector-store.backend` = `memory` \| `pgvector` | `mindconnect.persistence.vector-store.kind` = `memory` \| `file` \| `postgres` (unset follows `mindconnect.persistence.kind`) |

Every store choice now has the values `memory`, `file` and `postgres`: the task
queue and the file store as `mindconnect.<area>.persistence`, the vector store as
`mindconnect.persistence.vector-store.kind` like every other store. The file store and the vector store follow
`mindconnect.persistence.kind` as before; the turns' task queue does **not**, and
stays in memory unless `mindconnect.task-queue.persistence` says otherwise. A
value no store exists for is refused at start, naming the values there are.

Gone: `mindconnect.agent.tool-result.summarizer` (a long tool result is paged
and later replaced by a note that `fetch_tool_result` reads again),
`mindconnect.remote.url`, `mindconnect.remote.token` and `MC_REMOTE_TOKEN`
(the CLI has no remote mode any more).

New and worth knowing: `mindconnect.persistence.kind=memory` (nothing kept past the
process), `mindconnect.migrations.enabled`, `mindconnect.agent.sub-agents.max-depth`
(default 5), `mindconnect.sessions.delete-directory` (default `false`),
`mindconnect.llm.configs.<name>.*` and `mindconnect.llm.default-config`.

## What is kept, and for how long

- **Finished turns leave the task queue after an hour.**
  `mindconnect.task-queue.retention` (the key it had) now defaults to `1h` for
  the queue in memory, on files and in Postgres; in 0.8.4, unset kept the
  records forever. `0` keeps them. The Admin UI's task monitor shows finished
  turns for that hour; their messages stay with the session.
- **Sessions nobody uses can be deleted.** New `mindconnect.sessions.retention`
  deletes a session tree without activity for that long, never one with a
  running or waiting turn. Unset, sessions on files and in Postgres are kept
  for good, sessions in memory 24 hours. Only an installation
  (`ManagementRuntimeBuilder`, the Spring starters) deletes sessions.
- **Deleting a session cancels its unfinished turns**, with their tool calls
  and sub-agents.
- **`mc` ends an approval nobody answers after seven days**
  (`MC_APPROVAL_TIME_LIMIT`, e.g. `12h`, `30d`, `-1s` for none).

[What is kept and what is cleaned up](./persistence/retention.md) lists every retention
and what is not cleaned up automatically.

## Default model

The seeded `openai-default` config (and through `agent-default` every bundled
agent) now uses `${OPENAI_MODEL:gpt-6-luna}`; in 0.8.4 it was
`${OPENAI_MODEL:gpt-5.4-mini}`. Set `OPENAI_MODEL` to keep another model. A
config you stored yourself is not changed.

## REST and SSE

- `/api/agents` and `/api/skills` speak the runtime's shapes, `ManagedAgent` (`{id, version,
  status, createdAt, updatedAt, group, icon, welcomeMessage, definition: {name, description,
  instructions, modelSettings, tools, maxRounds, metadata}}`) and `Skill`: `POST` takes them
  whole, `PATCH` takes a JSON Merge Patch of them (see
  [REST API](./rest-api.md#changing-by-merge-patch)); `PUT /api/agents/{id}`,
  `PUT /api/agents/{id}/tools` and `PUT /api/skills/{id}` are gone. Read `agentId` for
  `agentDefinitionId`. A refused change answers `{error, code}` with 400, 403, 404 or 409
  (see [REST API](./rest-api.md#refusals)).
- `GET /api/version` is new and answered without sign-in: `{"version": "…", "api": 2}`.
  `api` rises only when the REST or SSE API breaks; a server without the endpoint
  (0.8.4 and earlier) speaks `1`. A client asks it first, and a client written for
  0.8.4 has to be updated ([REST API](./rest-api.md#version)). The published
  clients (`mc-clients`: launcher, chat, VS Code extension) up to 1.5.0 speak `1`;
  a @mc.version@ server needs their next release, which speaks `2`.
- `GET /api/sessions` answers with `{id, userId, parentId, agentId, title,
  type, status, workingDirectory, additionalDirectories, createdAt, turnId,
  turnStatus, agentOutdated, agentChangedInSession}`;
  `status` is `IDLE`, `BUSY`, `NEEDS_APPROVAL` or `NEEDS_INPUT`.
- `PUT /api/sessions/{id}/working-dir` is `PUT /api/sessions/{id}/directories`, with
  `workingDirectory` and `additionalDirectories` in the body (they were `workingDir`
  and `additionalDirs`).
- `GET /api/sessions/{id}/stream` resumes with `?lastSeq=` (was `afterSeq`).
- `DELETE /api/sessions/{id}/files` detaches by `?name=` (was `?file=`, an id or a name).
- `POST /api/vector-stores/stores/{name}/chunks` is gone: write a text with
  `PUT /api/vector-stores/stores/{name}/documents/{id}`.
- `GET /api/sessions/{id}/history` answers with the session's messages:
  `sequence`, `sentAt` and `message` (`type` `USER`, `ASSISTANT`, `TOOL_CALL`,
  `TOOL_DISPATCHED`, `TOOL_RESULT`, `INTERRUPTION` — what a call asked, with its
  answer; content parts with `kind`). It was
  `sequenceNum`, `senderType` and `content` as text.
- `GET /api/users/{id}/stream` sends `session_started`, `session_titled`,
  `session_status` and `session_deleted`; `turn_started`, `turn_finished`,
  `approval_requested`, `approval_answered`, `seq` and `afterSeq` are gone. A
  client that was away reads the session list anew.
- The chat stream ends a cancelled turn with `done`, whose `verdict`
  is `CANCELLED`, instead of `error`; every `done` frame carries the turn's answer as `text`. `GET /api/sessions/{id}/stream` closes a cancelled turn
  with that `done` frame and a failed one with an `error` frame, so a second
  client attached to the session learns that the turn is over. New frames: `steered`, and for what a tool call asks — an approval, a
  question of `ask_user` — `interruption_requested` and `interruption_resolved` (`verdict` `APPROVED`,
  `REJECTED`, `TIMED_OUT`, `ANSWERED`) in place of the approval frames. `GET /api/sessions/{id}/interruptions`
  lists the open questions of the whole session tree and `POST …/interruptions/{interruptionId}/answer`
  answers one, in place of `…/approvals` ([REST API](./rest-api.md#interruptions)).
- An approval is answered with a JSON body, no longer with `?approved=&scope=`:
  `{"approved": true}`, with `"remember": true` for the rest of the session (was
  `scope=session`), `{"approved": false, "text": "…"}` to reject, `{"text": "…"}`
  for a question. The answer is `{turns, notDelivered}`: 200 when delivered, 404
  when nothing waits under that id. `POST …/approvals/{callId}/continue` is gone
  and the answer has no stream: the turn goes on on `GET /api/sessions/{id}/stream`.
  The `incomplete` frame lists `interruptions` (was `pendingApprovals`).
- `tool_call_started`, `tool_call_result` and `tool_call_failed` carry the call's
  `callId`; `durationMs` is `null` where nobody measured it. The frames
  `reviewing`, `reviewer_decision`, `response_revised` and `sub_agent_error` are no
  longer sent, and the fields `reviewerName`, `finalText` and `blocked` are gone:
  `sub_agent_done` carries the sub-agent's answer in `text`
  ([the frames](./rest-api.md#chat)).
- Every `409 Conflict` has the body `{error, code, expectedVersion, storedVersion}`,
  with the code `STALE_VERSION`, `NAME_TAKEN`, `READ_ONLY`, `UNFINISHED_TURN` or
  `WRONG_KIND` ([REST API](./rest-api.md#refusals)). In 0.8.4 only a stale version
  had it; a taken skill name answered plain text.
- `DELETE /api/sessions/{id}/messages` answers 409 (`UNFINISHED_TURN`) for messages
  of a turn that has not ended: cancel the turn first.
- In Java, a cancelled turn is the event kind `cancelled`
  (`EventType.CANCELLED`, `SessionStreamEvent.Cancelled`) and `error`
  (`EventType.FAILED`, `SessionStreamEvent.Failed`) is a failed turn only.

## Data migrations

What runs by itself, once per namespace when it is first used after start
(the three for turn tasks once per installation, before the queue opens),
recorded in `mc_migration` (Postgres) or `<data>/<namespace>/system/migrations/`
(files):

| Migration | What it does |
|---|---|
| `earlier-runtime` | takes over the earlier runtime's agents and sessions, each with its id, a session's conversation becoming its messages; the earlier data stays where it is |
| `session-conversations` | moves the messages of sessions kept as conversations into the session's own repository |
| `namespace-created-by-and-users` | rewrites stored namespaces from `owner` and `members` to `createdBy` and `users` |
| `stored-keys-follow-java-names` | renames stored keys to the Java names: in a session's metadata `workingDir`, `additionalDirs`, `attachedFiles` to `workingDirectory`, `additionalDirectories`, `attachments`; in an agent's metadata (stored agents and sessions) `callableByAgents`, `responseReviewers` to `callable`, `reviewers`; in a tool binding `agentToolId` to `toolBindingId` and, in its overrides, `params`, `requiredParams` to `fixedParameters`, `requiredParameters`. Queued tasks are not rewritten; the old keys are still read |
| `workflow-steps-by-type-id` | rewrites stored workflow definitions so each step names its type by its id in `"type"` (`toolcall`, `foreach`, …) instead of by its Java class in `"@class"`; a step class it does not know, such as one a plugin brings, keeps its class name as its `"type"`. Instances of halted runs hold no steps and stay as they are. The old form is still read, so workflows from a registry package or a file written by hand keep loading |
| `memory-window-the-agent-form-wrote` | removes the memory setting `{"strategy": "window"}` (that key alone) from stored agents and from the agent copies sessions keep, a chat's own settings and sub-agent sessions included: the admin UI's agent form wrote it for an agent without a setting whenever it was saved, so without it such an agent gets the default, `compact`. A `window` with any other key, such as `maxMessages`, was chosen and stays. Queued turns are not rewritten |
| `tool-calls-follow-java-names` | in each tool call of a stored message, `name` becomes `toolName` |
| `inline-media-follows-java-names` | in an inline media source of stored messages and of messages waiting to steer, `data` becomes `base64Data` |
| `steering-text-becomes-content` | a message waiting to steer that kept its words in `text` gets them as `content` |
| `turn-task-state-follows-java-names` | in a finished turn task's state, `turnStatus` becomes `status` and `inputTokens`, `outputTokens` go into `usage` |
| `turn-task-inline-media-follows-java-names` | `data` becomes `base64Data` in the messages a turn task carries |
| `turn-task-outcome-current-form` | in a finished turn task's outcome, the status `WAITING_FOR_TOOLS` becomes `WAITING` and an answer kept as `text` becomes `answer` |

Also at the first start: stored secrets (LLM keys, connection credentials,
OAuth client secrets, index passwords, namespace and user variables) are
re-encrypted from `enc:…` (AES-ECB) to `enc:v2:…` (AES-GCM) with the same
`MINDCONNECT_ENCRYPTION_SECRET_KEY`. 0.8.4 cannot read `enc:v2`, so a downgrade
after the first start means entering every secret again. Vector stores kept
as JSONL files or `vs_*` tables are imported into their indexes once and left
in place.

`mindconnect.migrations.enabled=false` switches the migrations off.

A turn that runs or waits for an approval when you upgrade is **not** carried
over: let it end, answer it or stop it first. Its session goes on with the next
message.

What is not carried over and needs nothing from you: working-memory
snapshots and conversation summaries of the earlier runtime (the agent's
`memory` setting fits a long chat into the model's context anew).

What you do by hand:

- **Spring CLI data.** The CLI now works on `~/.mindconnect/data`
  (`$MC_HOME/data`) as user `local`, the same data as `mc`. 0.8.4 used `./data`
  as user `mcuser`; that data is neither moved nor deleted, and the CLI prints
  one line saying where it is. To keep using it, start the CLI with
  `--mindconnect.data.base-dir=./data --mindconnect.user.id=mcuser`.
- **Back up before the first start** (see above).

## Where to read on

- [Choose your level](./choose-your-level.md) — which builder for which program.
- [Architecture](./architecture.md), [Many users and namespaces](./many-users.md) and [Spring Boot](./spring-starter.md).
- [Plugins](./plugins.md) — what replaces a `RuntimeFeature`.
- [Persistence](./persistence/index.md) — the stores and their keys.
- [What is kept and what is cleaned up](./persistence/retention.md) — retentions and time limits.
- The full list of changes: the @mc.version@ section of `CHANGELOG.md`.
