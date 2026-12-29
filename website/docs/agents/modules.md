---
title: Modules
sidebar_position: 5
---

# Modules

What lies in which jar, level by level; what to add to your POM is on
[Dependencies & bundles](./dependencies.md). Which
builder to start from for which program is on [Choose your level](./choose-your-level.md);
the runnable examples are listed in the
[demo index](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo).

## Dependencies

A program does not add these modules one by one: it imports `mc-bom` and adds
the bundle of its level and its add-ons — see
[Dependencies & bundles](./dependencies.md). The tables below say which jar
holds what.

## The levels under `agents/`

The modules lie in one directory per level. The loop knows no session and no
management, the session and the tools know no management, and nothing outside
`platform/` knows the platform; `LevelDependencyTest` holds that on the POMs,
`AgentsArchitectureTest` on the bytecode.

| Directory | What lives there |
|-----------|------------------|
| `shared/` | The ids, the scope and their JSON form, shared by every level. |
| `loop/` | The agent loop on its own: one turn as rounds of model calls and tool calls, no storage. |
| `session/` | Sessions around the loop: the runtime API and the access API, turns on a task queue, the session stores, the capabilities as plugins. |
| `tools/` | The tool SPI and the tools: built-in (`core/`), mail and calendar (`office/`), MCP servers (`mcp/`), knowledge (`vector/`). |
| `vectorstore/` | The embedding index of the knowledge tools and the uploaded files, on files or on pgvector. A library beside the levels, used by `tools/vector/` and `mc-agent-plugin-filestore`. |
| `management/` | The product core without Spring: stored agents and sessions, skills, migration, and the installation around them — users, namespaces, credentials, extensions, the registry. |
| `platform/` | Delivery: the protocol and `mc`, plain Java; Spring lives under `platform/spring/` and nowhere else — the starters, the REST and screen libraries, security and the applications. `platform/quarkus/` serves the Admin UI on Quarkus from the same plain-Java modules. |
| `demo/` | Runnable examples, not published. |

A module's own adapters lie beside it: `-file` keeps its data on files (through
`mc-file-repo`), `-pg` on Postgres (through `mc-jdbc`, plain JDBC, no ORM — see
[Postgres](./persistence/postgres.md)), `-api` holds the interfaces and values
only. The last column names the foreign libraries a module brings at compile
scope; the SLF4J API, which most modules log through, is left out.

### `shared/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-domain` | The ids the area shares: `SessionId`, `UserId`, `AgentId`, `EntityId`. | — |
| `mc-agent-scope` | Who works where: `Namespace`, `Scope`, `ScopeSupplier`, `NamespaceMap`, the thread-bound scope of a server. | — |
| `mc-agent-jackson` | How the ids stand in JSON (`IdJsonModule`). | Jackson |

### `loop/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-loop-api` | The loop's API: the message a turn is made of, the loop and its round, `AgentDefinition`, skills, `PermissionRule`, and the ports for storage, the model, tools, skills, agents and tool execution. | — |
| `mc-agent-loop` | The loop itself: rounds of model and tool calls, skills, `ask_user`, approval rules, sub-agents (`run_agent`, `run_agents`, `list_agents`), skill and agent files read from a directory, the tools an agent's bindings shape (`BoundToolResolver`). | — |
| `mc-agent-loop-jackson` | A turn's message and its parts in JSON for an API, in the shape a session file keeps them (`TurnMessageJsonModule`). | Jackson |
| `mc-agent-loop-builder` | `AgentLoopBuilder`, the one way to put a loop together; takes the model of a config, our tool plugins and MCP servers from optional modules when present. | — |
| `mc-agent-loop-llm` | The loop's model on the LLM gateway (`LlmChatModelGateway`, `SingleConfigLlmChatGateway`), for the loop and the session. | — |
| `mc-agent-loop-tools` | The tools of a tool registry offered to a loop (`ToolRegistryResolver`). | — |
| `mc-agent-loop-tool-annotation` | Annotated methods as tools: `@ToolMethod`, `@ToolParameter`, `MethodToolResolver.of(object)`. | — |
| `mc-agent-loop-scripted-model` | A model that follows a script, for tests without a provider: `ScriptedModel` answers, calls tools, fails or holds as the test says and keeps what it was asked. | — |
| `mc-agent-loop-pebble` | The prompt renderer on Pebble (`PebblePromptRenderer`, `PebblePromptPlugin`). | Pebble |

### `session/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-bundle` | Entry bundle, no code: see [Dependencies & bundles](./dependencies.md). | — |
| `mc-agent-session-api` | The runtime API: `SessionRuntime`, whose `openSession` hands out a `SessionHandle`, with its `SessionService` and `TurnService`, the ports agents, tools, skills, guards, the model and the session store sit behind, the hook points. | — |
| `mc-agent-access-api` | Who may do what: `AccessPolicy`, `AccessPrincipal`, `AccessAction`, `AccessResource`, `AccessGuard` and `AccessGrantFollower` for the modules below the management, and what a plugin contributes — `AccessRule`, `GroupProvider`, `AccessAuditListener` — see [Permissions](./permissions.md). The default policy, which knows the namespaces, is `mc-namespace-access` under `management/`. | — |
| `mc-agent-session` | What the runtime does whatever runs the turns: sessions opened, changed and forked, their events, the stores in memory; skills, tool search, sub-agents, guards and permissions as core plugins. Runs no turn itself. | — |
| `mc-agent-session-taskqueue` | Runs turns on the task queue (`TaskQueuePlugin`): a turn is a task, each tool call a child task. | — |
| `mc-agent-session-taskqueue-file` | The turns' task queue on files (`FileTaskQueuePlugin`), so a waiting turn survives a restart. | — |
| `mc-agent-session-builder` | `SessionRuntimeBuilder`: the runtime for a Java program — see [Quickstart](./quickstart.md) and [Architecture](./architecture.md). | — |
| `mc-agent-session-file` | Sessions and their messages on files (`FileSessionRepositoryPlugin`). | Jackson |
| `mc-agent-session-pg` | Sessions on Postgres, a JSONB document per session. | — |
| `mc-access-sql` | The access filter as SQL for the stores on Postgres: `AccessFilterSql` turns an `AccessFilter` into an `mc-jdbc` `SqlCondition` on a table's owner and key columns — see [Lists are filtered in the store](./permissions.md#lists-are-filtered-in-the-store). The policy that makes the filter is `mc-namespace-access` under `management/`. | — |
| `mc-agent-session-directory` | What a session finds in the home and the working directory: `AGENTS.md`, `SKILL.md` files, agent files, `settings.json`. | Jackson |
| `mc-agent-session-directory-builder` | `DirectorySessionRuntimeBuilder`: one person on one machine, everything under `~/.mindconnect` — see [Coding harness on a home directory](./coding-harness.md). | — |
| `mc-agent-session-view` | A session's events as the views a client shows (`TurnEventView`), drawn on by the REST API and the CLI. | — |
| `mc-agent-plugins-standard` | What a runtime can leave out, a plugin each: [memory](./memory.md), attachments, tool results, reviewers, session titles, date and time. | — |
| `mc-agent-plugin-llm` | The model port over the LLM gateway in the registry (`ModelGatewayPlugin`). | Jackson |
| `mc-agent-plugin-toolregistry` | A session's tools from an installation's tool registry, with the operator's settings and the user's own tools laid over an agent's (`ToolRegistryPlugin`). | — |
| `mc-agent-plugin-filestore` | The files of an installation (`FileStorePlugin`): uploads, their vector stores, the reader that hands a model a file. | — |
| `mc-agent-plugin-jtokkit` | Real token counts instead of an estimate (`JtokkitTokenizerPlugin`). | jtokkit |
| `mc-agent-plugin-llmtrace` | Traces of model calls, the listener that records them, the store in memory. | — |
| `mc-agent-plugin-llmtrace-file` | The traces on files. | Jackson |
| `mc-agent-plugin-llmtrace-pg` | The traces on Postgres. | — |

### `tools/`

How to write a tool: [Tools](./tools.md); what the shipped
ones do: [Built-in tools](./built-in-tools.md).

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-tool-api` | The tool SPI: how a tool is bound and registered, `ToolProvider`, `ToolRequest`, `ToolRegistry`, `WorkspaceFiles`. | — |
| `mc-agent-tool` | Its implementation: `SpiToolRegistry`, the configured and overlay registries, the connection decorator, `LocalWorkspaceFiles`. | — |
| `mc-agent-tool-file` | The operator's tool settings on files, one JSON document per namespace. | Jackson |
| `mc-agent-tools-builtin` | Files, workspace and bash; no network. | — |
| `mc-agent-tools-web` | HTTP fetch, web search, HTML to Markdown; documents only with `mc-agent-tools-document`. | jsoup, OkHttp, Jackson |
| `mc-agent-tools-web-browser` | Headless Chromium for script-rendered sites (about 150 MB download). | Playwright |
| `mc-agent-tools-document` | PDF, Word and text parsing, and the `DocumentTextReader` the web tools read documents with. | Tika, PDFBox, POI, jsoup, Jackson |
| `mc-agent-tools-code` | `code_execute`: snippets in disposable docker or podman containers. | — |
| `mc-agent-tools-workflow` | Stored workflows as tools, one per workflow. | Jackson (with YAML) |
| `mc-agent-tools-virtual-env` | File tools, bash and `code_execute` on a virtual environment server instead of this machine (`VirtualEnvPlugin`). | Jackson, Nimbus JOSE+JWT |
| `mc-agent-tools-todo` | A session's todo list: the tools, the service, the store in memory and on files. | Jackson |
| `mc-agent-tools-todo-pg` | The todo lists on Postgres. | — |
| `mc-agent-tools-usermemory` | What an agent remembers of a user: the tools, the service, the store in memory and on files. | Jackson |
| `mc-agent-tools-usermemory-pg` | The users' memory on Postgres. | — |
| `mc-mail-api` | `MailStore` (folders, search, reading, sending) and `MailProvider`, the seam a kind of mailbox plugs into. | — |
| `mc-mail` | `MailAccounts`: the mailboxes a user attached, opened through every `MailProvider` on the classpath. | — |
| `mc-mail-imap` | IMAP, POP3 and SMTP as a mailbox, with its card and Test button. | Angus Mail |
| `mc-mail-index` | The window index of the newest mail per folder, which lists and searches answer from. | Jackson |
| `mc-mail-views` | A list of mail as a view with its state (`MailListView`), kept on files or Postgres. | Jackson |
| `mc-agent-tools-mail` | The mail tools (`mail_list`, `mail_read`, `mail_send`, …) over every mailbox of a user. | — |
| `mc-calendar-api` | `CalendarStore` (calendars, appointments) and `CalendarProvider`. | — |
| `mc-calendar-caldav` | CalDAV as a calendar account, with its card and Test button. | — |
| `mc-agent-tools-calendar` | The calendar tools (`calendar_events`, `calendar_create`, …) over every calendar account of a user. | — |
| `mc-mcp-gateway-api` | The contracts of MCP access: `McpGateway`, `McpRegistryAdmin`, `McpCatalog`, the stores, `McpServerRegistration`. | — |
| `mc-mcp-gateway` | The in-process gateway: registrations and discovery cache on files or in memory, the Docker catalog, `McpGatewayPlugin`, `FileMcpStorePlugin`. | Jackson (with YAML) |
| `mc-mcp-gateway-pg` | The gateway's registrations and discovery cache on Postgres. | — |
| `mc-mcp-export-api` | The contracts of serving tools over MCP: `McpExportDefinition`, `McpExportService`, `McpExportAdmin`, `McpExportRepository`. | — |
| `mc-mcp-export` | The service behind an MCP endpoint of our own: an export's tools listed and called for a caller, exports in memory or as files (`FileMcpExportStorePlugin`), the protocol on parsed JSON (`McpExportJsonRpcAdapter`), `McpExportPlugin`. | Jackson |
| `mc-mcp-export-pg` | The MCP exports in Postgres (`mc_mcp_export`). | — |
| `mc-mcp-export-rest` | The MCP endpoint of our own tools: `POST /api/mcp/{name}`, streamable HTTP without a session. | Spring Web |
| `mc-mcp-proxy` | One MCP server over stdio or streamable HTTP. | MCP Java SDK, Jackson |
| `mc-agent-tools-mcp` | Every registered server's tools as agent tools, one `ToolProvider`. | — |
| `mc-agent-tools-vector` | The `knowledge` tool group: `vector_upsert`, `vector_search`, `vector_delete_file`, `vector_ingest_file`, over the runtime's `VectorStoreService`. | — |

### `vectorstore/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-vector-store-api` | The vector stores' domain and ports: `VectorStoreService`, the `VectorStore` handle, templates, indexes, `EmbeddingIndex`. | — |
| `mc-vector-store` | The service, the store and index definitions in memory, `DefaultChunker` (splits text by the runtime's `TokenCounter`), the index on the heap and `VectorStorePlugin`. | — |
| `mc-vector-store-file` | Definitions and indexes on files (`FileVectorStorePlugin`). | Jackson |
| `mc-vector-store-pgvector` | Definitions on Postgres and the index in a pgvector table (`PgVectorStorePlugin`). | PostgreSQL driver, Jackson |

See [Knowledge (vector stores)](./knowledge.md).

### `management/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-management-bundle` | Entry bundle, no code: see [Dependencies & bundles](./dependencies.md). | — |
| `mc-agent-mcp-bundle` | Add-on bundle for MCP servers, no code: see [Dependencies & bundles](./dependencies.md). | — |
| `mc-agent-postgres-bundle` | Add-on bundle for every store in Postgres without Spring, no code: see [Dependencies & bundles](./dependencies.md). | PostgreSQL driver |
| `mc-agent-management-api` | What a screen or an operator does beside running turns: `AgentManagement`, `SessionManagement`, `ManagementRuntime`, the one interface for every client, with users and namespaces, and `LocalManagementRuntime` with `in(scope)`, the runtime acting in one namespace for one user; `ManagedSessionHandle`, a session handle that acts for the caller it was opened by. | — |
| `mc-agent-management` | That API on stores (`ManagementPlugin`), `DirectoryPlugin`, `SkillSourcePlugin`, `AgentJson`. | Jackson |
| `mc-agent-management-builder` | `ManagementRuntimeBuilder`: one installation for a Java program, on files — see [Many users and namespaces](./many-users.md). | — |
| `mc-agent-management-file` | Stored agents on files. | Jackson |
| `mc-agent-management-pg` | Stored agents on Postgres. | — |
| `mc-agent-management-initialdata` | The bundled agents, skills, LLM configs and workflows read from `initial-data/`, a record's difference from its seed, the seeding of each namespace on first use and the migrations against the seeds. | Jackson |
| `mc-agent-management-skill` | Stored [skills](./skills.md), their repository port and the store in memory. | — |
| `mc-agent-management-skill-file` | The skills on files. | Jackson |
| `mc-agent-management-skill-pg` | The skills on Postgres. | — |
| `mc-agent-management-workflow` | The agents on the [workflow engine](/workflow/overview), as plain plugins: a store's ingestion workflow (`IngestionWorkflowPlugin`), `run_workflow` for a project's workflows (`ProjectWorkflowPlugin`), and the invokers of the agent-call and tool-call steps. Apart so `mc-agent-management` does not bring the engine. | — |
| `mc-agent-migration` | Migrations of stored data as Java classes, run once per namespace and logged. | Jackson |
| `mc-agent-migration-pg` | The migration log and the earlier runtime's tables on Postgres. | — |
| `mc-user-api` | Users and their API tokens: `UserService`, `ApiTokenService`, `NotificationService`, `UserToolService`. | — |
| `mc-user` | The services, the stores in memory, the users' plugin. | — |
| `mc-user-file` | The user stores on files (`FileUserPlugin`). | Jackson |
| `mc-user-pg` | The user stores on Postgres. | — |
| `mc-namespace-access` | The default policy of the rules, the default rules, the group providers of the namespace roles and the installation's admins, the tool filter (`AccessPlugin`). Its API, which every level asks, and the filter as SQL lie under `session/`: `mc-agent-access-api`, `mc-access-sql`. | — |
| `mc-namespace-api` | Namespaces and who belongs to them: `NamespaceService`. | — |
| `mc-namespace` | The service, the store in memory, the namespaces' plugin. | — |
| `mc-namespace-file` | The namespaces on files. | Jackson |
| `mc-namespace-pg` | The namespaces on Postgres. | — |
| `mc-credentials-api` | A user's connections to external services: `ConnectionService`, OAuth providers. | — |
| `mc-credentials` | The service, OAuth with refresh, encryption at rest, the stores in memory (`CredentialsPlugin`). | Jackson |
| `mc-credentials-jackson` | The JSON form of stored credentials. | Jackson |
| `mc-credentials-file` | The connections on files. | Jackson |
| `mc-credentials-pg` | The connections on Postgres. | — |
| `mc-extension-api` | What an [extension](./admin-ui/extensions.md) is: manifest, routes, menu entries, content per namespace; `ExtensionService`. | — |
| `mc-extension` | The service, the classpath loader and audit, the stores in memory. | Jackson |
| `mc-extension-file` | The extension decisions on files. | Jackson |
| `mc-extension-pg` | The extension decisions on Postgres. | — |
| `mc-agent-registry-api` | What a [registry](./registry.md) is: `RegistryService`, `RegistryClient`, `RegistrySourceRepository`, `RegistryInstaller`. | — |
| `mc-agent-registry` | The import service and the installers for LLM configs, agents and skills (`RegistryPlugin`). | Jackson |
| `mc-agent-registry-github` | The GitHub client: raw files over HTTPS. | Jackson |
| `mc-agent-registry-file` | The configured registries on files. | Jackson |
| `mc-agent-registry-pg` | The configured registries on Postgres. | — |
| `mc-agent-registry-initialdata` | The registries an installation starts with. | Jackson |
| `mc-agent-registry-workflow` | The workflow installer, apart so the registry does not bring the workflow engine. | Jackson |

### `platform/` — plain Java

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-protocol` | The protocol vocabulary: `Response`, `ConversationItem`, `Conversation`, events and commands. | — |
| `mc-agent-protocol-runtime` | The protocol on the runtime: a response is a turn, a session a managed session. | Jackson |
| `mc-agent-api-service` | What the REST API and the Admin UI do behind their endpoints: chats, session files, vector stores, transcriptions, session costs, the task monitor, tool test calls, namespace members, the caller and the access to a session — without Spring. | Jackson |
| `mc-agent-ui-shared` | What the Admin UI and the chat screens both use, without Spring: the form body, the component contract, the tool picker, the connection chips, whose session a chat is. | — |
| `mc-agent-admin-ui-service` | The [Admin UI](./admin-ui/index.md) without Spring: the UI services behind the screens' endpoints, pages, components, routes, and the services behind them. | Jackson |
| `mc-agent-registry-admin-ui-service` | The *Registry* screen without Spring: its UI services, pages and components. | — |
| `mc-mcp-export-admin-ui-service` | The *MCP Exports* screen without a framework: its UI service, list and form, and what adds them to the admin UI of a host. | — |
| `mc-mcp-gateway-admin-ui-service` | The *MCP Servers* screen without Spring: its UI service, pages and form parts. | Jackson |
| `mc-agent-chat-ui-service` | The chat screens without Spring: the UI services behind the chat's endpoints, pages, components, routes and the streams a page listens to, assembled by `ChatUi` from the `ManagementRuntime` and what the host hands in (`ChatUiInput`). | Jackson |
| `mc-agent-protocol-openai` | The protocol against the OpenAI Responses and Conversations API. | Jackson |
| `mc-agent-command-app` | `mc`, the runtime as a shell command — see [CLI](./cli.md#mc-the-runtime-as-a-shell-command). An application. | Jackson, SLF4J Simple |
| `mc-agent-host` | What a host does whatever framework wires it: how its runtime begins (`HostRuntime`), which namespace a request works in (`RequestScopeResolver`), the namespace prefix of an address, the host's part of the namespaces, the dev user of a host without sign-in and the record of who signed in. The Spring starters and the Quarkus modules both call it. | SLF4J |
| `mc-agent-workflow-host` | What a host of the runtime adds to the workflow admin, whatever framework wires it: the admin service on the runtime's stores and runner (`WorkflowAdminHost`), the check that whoever starts a stored workflow may use it, the request's scope on a run's thread, and the agent-call and tool-call steps in the editor. | — |
| `mc-agent-seeds` | Resources only: the [initial data](./initial-data.md) the CLI and the Admin UI ship. | — |
| `mc-agent-seeds-workflow` | Resources only: the example workflows the Admin UI ships, on Spring and on Quarkus. | — |

### `platform/spring/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-starter-bundle` | Entry bundle, no code: see [Dependencies & bundles](./dependencies.md). | — |
| `mc-agent-starter-session` | The one runtime of a Spring Boot application, built with `ManagementRuntimeBuilder` from the `mindconnect.*` properties and the application's `Plugin` beans — see [Spring Boot](./spring-starter.md#the-same-runtime-in-spring-boot); `SpringServiceBeanPlugin`, which lists beans as services of the runtime. The stores on files and in memory; Pebble and JTokkit where the application has them (the bundle does). | Spring Boot |
| `mc-agent-starter-file` | `mindconnect.persistence.kind=file`, the default: the installation-wide stores on files. | Spring Boot |
| `mc-agent-starter-postgres` | `mindconnect.persistence.kind=postgres`: the pooled `DataSource`, the same stores on Postgres and the turns' task queue there (`mindconnect.task-queue.persistence=postgres`). | Spring Boot, HikariCP, PostgreSQL driver |
| `mc-agent-starter-namespace` | Namespaces for a server: makes the runtime's scope strict (`StrictScope`), binds the namespace and user of each request, and hands the namespaces what the host adds. | Spring Boot, Spring Web, Jackson |
| `mc-agent-starter-registry` | The registry for a server. | Spring Boot |
| `mc-agent-starter-extension` | The extensions of an installation. | Spring Boot, Jackson |
| `mc-agent-starter-workflow` | Workflows for a server: the stores per namespace, the admin's runs, and the plugins of `mc-agent-management-workflow` wired in. | Spring Boot |
| `mc-agent-starter-mcp` | The MCP gateway for a server: file or Postgres stores, bundled registrations, catalog. | Spring Boot |
| `mc-agent-starter-virtual-env` | The virtual environment server's tools for a server, with the endpoint for the on-behalf tokens' key. | Spring Boot |
| `mc-agent-starter-scripted-model` | Adds `mc-llm-model-scripted` to a Spring server under test, the LLM provider `scripted`: the user message scripts what the "model" does — tool calls, sub-agents, streamed or held answers, provider errors — and no model is asked. Off unless `mindconnect.llm.scripted.enabled=true`; in no distribution. | Spring Boot, Jackson |
| `mc-agent-security` | Login and API-token security for both applications. | Spring Security, OAuth2 resource server |
| `mc-agent-api-rest` | The [REST API](./rest-api.md) as a library. | Spring Web, springdoc, Jackson, OkHttp |
| `mc-agent-api-responses-rest` | The OpenAI Responses API shape over the runtime. | Spring Web |
| `mc-agent-admin-ui-rest` | The [Admin UI](./admin-ui/index.md) as a library on Spring: the configurations, controllers, filters and interceptors serving `mc-agent-admin-ui-service` under `/admin/**`, and the SPA assets. | Spring Web, Spring Security, OAuth2 client, Jackson, OkHttp |
| `mc-agent-chat-ui-rest` | The chat screens on Spring, embedded by the Admin UI: the configuration that makes `ChatUi` a bean and its UI services beans, serving them under `/chat/**`, and the chat's scripts and styles. | Spring Web, Spring Security, OAuth2 client, Jackson |
| `mc-agent-voice-websocket` | [Voice conversations](./voice.md) as a library: the conversation, its protocol, the WebSocket handler and the handshake check. No Spring wiring. | Spring WebSocket, Jackson |
| `mc-agent-starter-voice` | Registers the voice endpoint (`/api/voice`, and `/chat/voice` for the server's own pages); a server adds it as a dependency and the endpoint registers itself. The Admin UI app has it. | Spring Boot |
| `mc-agent-registry-admin-ui-rest` | Adds the *Registry* screen to the admin UI of a Spring host. | Spring Boot |
| `mc-mcp-export-admin-ui-rest` | Adds the *MCP Exports* screen and its menu entry to the admin UI of a Spring host. | Spring Boot |
| `mc-mcp-gateway-admin-ui-rest` | Adds the *MCP Servers* screen to the admin UI of a Spring host. | Spring Boot |
| `mc-agent-api-app` | Application: the agent server, REST and SSE. | Spring Boot, Jackson, OkHttp |
| `mc-agent-admin-ui-app` | Application: the Admin UI, port 9090, with the mail and calendar tools. | Spring Boot, Spring Security, OAuth2 client |
| `mc-agent-cli` | Application: the terminal chat client in one JVM ([CLI](./cli.md)). Not in the BOM. | Spring Boot |
| `mc-agent-smoke-tests` | Tests only: the Admin UI app started on the scripted model and driven over HTTP and Server-Sent Events, as a client sees it. Not in the BOM, not published. | — |
| `mc-agent-browser-tests` | Tests only: the same running application, its chat opened in headless Chromium, for what only shows when the page draws. Opt-in with `-Pbrowser-tests`; skips itself without an installed Chromium. Not in the BOM, not published. | Playwright |

### `platform/quarkus/`

The Admin UI on [Quarkus](./quarkus.md), cut like `platform/spring/`. The modules hold
wiring only: the screens are `mc-agent-admin-ui-service` and `mc-agent-chat-ui-service`,
what a host decides is `mc-agent-host`. No module here knows one of `platform/spring/`
and none there knows one of these; Quarkus, Vert.x and CDI are used nowhere else under
`agents/` (`LevelDependencyTest`, `AgentsArchitectureTest`).

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-quarkus-parent` | Parent POM: the Quarkus BOM in front of the Spring Boot one. Not in the BOM. | — |
| `mc-agent-quarkus-ui-endpoint` | The routes of a `UiRouter` on the Vert.x router Quarkus serves HTTP with — request, session, uploads, files, Server-Sent Events — and the beans that finish the router. The counterpart of the Semantic UI's adapter for Spring MVC; knows no agent. | Quarkus, Vert.x Web, Jackson |
| `mc-agent-quarkus-session` | The one runtime of a Quarkus application as CDI beans, built from its configuration and its `Plugin` beans. The counterpart of `mc-agent-starter-session`. | Quarkus |
| `mc-agent-quarkus-security` | Who a request is made by: for now the one dev user of a host without sign-in. The counterpart of `mc-agent-security`. | Quarkus |
| `mc-agent-quarkus-namespace` | Namespaces for a server: the `/ns/{namespace}` prefix, the scope bound around every call, a strict scope supplier. The counterpart of `mc-agent-starter-namespace`. | Quarkus |
| `mc-agent-quarkus-chat-ui` | The chat screens as beans, mounted on the application's router. The counterpart of `mc-agent-chat-ui-rest`. | Quarkus |
| `mc-agent-quarkus-workflow` | The workflow admin as beans: its service on the runtime's stores, the request's scope on a run's thread, its screens as endpoints of the Admin UI. The counterpart of `mc-agent-starter-workflow`. | Quarkus |
| `mc-agent-quarkus-mcp-export` | The MCP endpoint of our own tools, `POST /api/mcp/{name}`, and the *MCP Exports* screen with its menu entry. The counterpart of `mc-mcp-export-rest` and `mc-mcp-export-admin-ui-rest`. | Quarkus, Vert.x |
| `mc-agent-quarkus-admin-ui` | The Admin UI as beans: `AdminUi`, its guards around every call, the branding assets, the *Registry* screen. The counterpart of `mc-agent-admin-ui-rest`. | Quarkus, OkHttp |
| `mc-agent-quarkus-admin-ui-app` | Application: the Admin UI on Quarkus with the chat, the workflow screens and the mail and calendar tools, port 9090, stores on files or in Postgres, no sign-in. | Quarkus |

### `demo/`

Not published; each runs with `mvn exec:java`. What each class shows is in the
[demo index](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo).

| Module | Shows |
|--------|-------|
| `mc-agent-loop-demo` | The bare loop on `AgentLoopBuilder`: a tool from a method, approvals, a question. |
| `mc-agent-loop-tools-demo` | The loop with the shipped tools. |
| `mc-agent-mcp-demo` | MCP servers in a loop and in a session runtime. |
| `mc-agent-session-demo` | Sessions on `SessionRuntimeBuilder`: approvals, steering, guards, hooks, streaming, an image in a question, sessions across a restart. |
| `mc-agent-directory-demo` | `DirectorySessionRuntimeBuilder`: a coding agent in a project directory, a company's harness and rules, parallel sessions. |
| `mc-agent-management-demo` | `ManagementRuntimeBuilder`: a user's own tool, namespaces, stored agents and sub-agents, a user's session list with its status, and a session renamed, given another agent and cut back to ask again. |
| `mc-agent-settings-demo` | Typed settings pick the stores: the same `SessionRuntime` and `ManagementRuntime` in memory, on files and in Postgres, the traces alone in a database of their own, agents and skills from the database, the home and the project. |
| `mc-agent-spring-demo` | The smallest Spring Boot application on `mc-agent-starter-bundle`: one runner asks one question. |
| `mc-agent-voice-demo` | A microphone and a speaker on the [voice WebSocket](./voice.md) of a running server, with the JDK alone: push to talk, the answer streamed and spoken. |
| `mc-extension-demo` | The worked example of an [extension](./admin-ui/extensions.md). |

## From the other areas

The agents area builds on modules of the other areas; the bundles bring the ones
a program needs.

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-llm-model-api` | What a model implements (chat, embedding, transcription, speech), on the JDK alone. | — |
| `mc-llm-model-standard` | Our models: OpenAI, Azure OpenAI, OpenAI-compatible servers, Claude, Gemini. | OkHttp, Jackson |
| `mc-llm-model-assemblyai` | Speech-to-text through AssemblyAI, for configs of the provider `ASSEMBLYAI`. | OkHttp, Jackson |
| `mc-llm-model-scripted` | The LLM provider `scripted` for a server under test, without Spring: `ScriptedModelPlugin` hands a runtime the provider and its model, which answers from the script in the user message. A host adds it on purpose; in no distribution. | Jackson |
| `mc-llm-gateway-api` | Calling a model by its config's name: `LlmChatGateway` and its siblings — see [LLM gateway](./llm-gateway.md). | — |
| `mc-llm-gateway` | The gateway: routing by config name, aliases, fallbacks, retry and throttling. | — |
| `mc-llm-builder` | `LlmGatewayBuilder`, the gateway without wiring it by hand. | Jackson |
| `mc-llm-management-api`, `mc-llm-management`, `mc-llm-management-file`, `mc-llm-management-pg` | LLM configs and prices: the API, the services and stores in memory with the `llm-configs` plugin, on files, on Postgres. | Jackson (`-file`) |
| `mc-file-store-api`, `mc-file-store`, `mc-file-store-file`, `mc-file-store-pg` | The file store of uploads: the ports and `FileStoreBackend` SPI, the backend picked by type, on the filesystem, on Postgres. | Jackson (`-file`), PostgreSQL driver (`-pg`) |
| `mc-task-queue`, `mc-task-queue-file` | The task queue turns run on, and its stores on files. | Jackson (`-file`) |
| `mc-file-repo`, `mc-jdbc` | The document store on files and the JDBC helper the `-file` and `-pg` adapters build on; `SqlCondition` puts a `WHERE` condition and its parameters together. | Jackson |
