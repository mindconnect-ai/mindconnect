---
title: Modules
sidebar_position: 5
---

# Modules

What to add to your POM comes first; what lies in which jar after it. Which
builder to start from for which program is on [Entry points](./entry-points.md);
the runnable examples are listed in the
[demo index](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo).

## Dependencies — one per use case

A program does not have to know the modules below. It imports the BOM, which
manages the version of every module, and adds one entry bundle per use case
and one per add-on. A bundle has no code, only dependencies, so it is declared
with `<type>pom</type>`:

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
    <!-- An agent in my program: loop, sessions, model, built-in tools, stores on files. -->
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-bundle</artifactId>
        <type>pom</type>
    </dependency>
    <!-- Add-on: the tools of MCP servers, registered once and switched on per user. -->
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-mcp-bundle</artifactId>
        <type>pom</type>
    </dependency>
</dependencies>
```

| Entry | Use it for | What it brings |
|-------|------------|----------------|
| `mc-agent-bundle` | An agent embedded in a plain Java program: a loop, or sessions | `AgentLoopBuilder` and `SessionRuntimeBuilder`; the model of an `LlmConfig` with our providers (`mc-agent-loop-llm`, `mc-llm-builder`, `mc-llm-model-standard`); the built-in file, bash and web tools; tools from annotated methods; sessions and the turns' task queue on files. A loop-only program carries the session modules too: our own jars, no foreign one. |
| `mc-agent-management-bundle` | One installation for several users and namespaces, without Spring | `mc-agent-bundle` and `ManagementRuntimeBuilder`: users, namespaces, stored agents and skills, each user's own tools and the tool registry, on files. |
| `mc-agent-starter-bundle` | A Spring Boot application | The session starter with the stores on files (`mc-agent-starter-session`, `mc-agent-starter-file`), Pebble templates and JTokkit token counts, the built-in file, bash and web tools, the tools of MCP servers with the gateway's starter. |
| `mc-agent-mcp-bundle` | Add-on: MCP servers, beside `mc-agent-bundle` or `mc-agent-management-bundle` | `McpServer` for a loop; `McpGatewayPlugin` with its registrations on files (`FileMcpStorePlugin`), the tool registry, and the users' own tools on files that switch a server on per user. |

What stays one module, added by itself where it is wanted: `mc-agent-session-directory-builder`
(`DirectorySessionRuntimeBuilder`, one person on one machine, beside
`mc-agent-bundle`), the other tools (`mc-agent-tools-document`,
`mc-agent-tools-code`, `mc-agent-tools-web-browser`, …) and, in a Spring Boot
application, the starters for Postgres, namespaces, the agent registry,
extensions, workflows and the virtual environment (`mc-agent-starter-postgres`,
`mc-agent-starter-namespace`, `mc-agent-starter-registry`,
`mc-agent-starter-extension`, `mc-agent-starter-workflow`,
`mc-agent-starter-virtual-env`).


## The levels under `agents/`

The modules lie in one directory per level. The loop knows no session and no
management, the session and the tools know no management, and nothing outside
`platform/` knows the platform; `LevelDependencyTest` holds that on the POMs,
`AgentsArchitectureTest` on the bytecode.

| Directory | What lives there |
|-----------|------------------|
| `shared/` | The ids, the scope and their JSON form, shared by every level. |
| `loop/` | The agent loop on its own: one turn as rounds of model calls and tool calls, no storage. |
| `session/` | Sessions around the loop: the runtime API, turns on a task queue, the session stores, the capabilities as plugins. |
| `tools/` | The tool SPI and the tools: built-in (`core/`), mail and calendar (`office/`), MCP servers (`mcp/`), knowledge (`vector/`). |
| `vectorstore/` | The embedding index of the knowledge tools and the uploaded files, on files or on pgvector. A library beside the levels, used by `tools/vector/` and `mc-agent-plugin-filestore`. |
| `management/` | The product core without Spring: stored agents and sessions, skills, migration, and the installation around them — users, namespaces, credentials, extensions, the registry. |
| `platform/` | Delivery: the protocol and `mc`, plain Java; Spring lives under `platform/spring/` and nowhere else — the starters, the REST and screen libraries, security and the applications. |
| `demo/` | Runnable examples, not published. |

A module's own adapters lie beside it: `-file` keeps its data on files (through
`mc-file-repo`), `-pg` on Postgres (through `mc-jdbc`, plain JDBC, no ORM — see
[Persistence](./persistence.md#postgres)), `-api` holds the interfaces and values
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
| `mc-agent-loop-builder` | `AgentLoopBuilder`, the one way to put a loop together; takes the model of a config, our tool plugins and MCP servers from optional modules when present. | — |
| `mc-agent-loop-llm` | The loop's model on the LLM gateway (`LlmChatModelGateway`, `SingleConfigLlmChatGateway`), for the loop and the session. | — |
| `mc-agent-loop-tools` | The tools of a tool registry offered to a loop (`ToolRegistryResolver`). | — |
| `mc-agent-loop-tool-annotation` | Annotated methods as tools: `@ToolMethod`, `@ToolParameter`, `MethodToolResolver.of(object)`. | — |
| `mc-agent-loop-scripted-model` | A model that follows a script, for tests without a provider: `ScriptedModel` answers, calls tools, fails or holds as the test says and keeps what it was asked. | — |
| `mc-agent-loop-pebble` | The prompt renderer on Pebble (`PebblePromptRenderer`, `PebblePromptPlugin`). | Pebble |

### `session/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-bundle` | Entry bundle, no code: see [above](#dependencies--one-per-use-case). | — |
| `mc-agent-session-api` | The runtime API: `SessionRuntime` with its `SessionService` and `TurnService`, the ports agents, tools, skills, guards, the model and the session store sit behind, the hook points. | — |
| `mc-agent-session` | What the runtime does whatever runs the turns: sessions opened, changed and forked, their events, the stores in memory; skills, tool search, sub-agents, guards and permissions as core plugins. Runs no turn itself. | — |
| `mc-agent-session-taskqueue` | Runs turns on the task queue (`TaskQueuePlugin`): a turn is a task, each tool call a child task. | — |
| `mc-agent-session-taskqueue-file` | The turns' task queue on files (`FileTaskQueuePlugin`), so a waiting turn survives a restart. | — |
| `mc-agent-session-builder` | `SessionRuntimeBuilder`: the runtime for a Java program — see [Embedding](./embedding.md). | — |
| `mc-agent-session-file` | Sessions and their messages on files (`FileSessionRepositoryPlugin`). | Jackson |
| `mc-agent-session-pg` | Sessions on Postgres, a JSONB document per session. | — |
| `mc-agent-session-directory` | What a session finds in the home and the working directory: `AGENTS.md`, `SKILL.md` files, agent files, `settings.json`. | Jackson |
| `mc-agent-session-directory-builder` | `DirectorySessionRuntimeBuilder`: one person on one machine, everything under `~/.mindconnect` — see [Embedding](./embedding.md#one-person-on-one-machine-without-management). | — |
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

How to write a tool: [Creating a tool](./creating-a-tool.md); what the shipped
ones do: [Built-in tools](./built-in-tools.md).

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-tool-api` | The tool SPI: how a tool is bound and registered, `ToolFactory`, `MultiToolProvider`, `ToolRegistry`, `WorkspaceFiles`. | — |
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
| `mc-mcp-proxy` | One MCP server over stdio or streamable HTTP. | MCP Java SDK, Jackson |
| `mc-agent-tools-mcp` | Every registered server's tools as agent tools, one `MultiToolProvider`. | — |
| `mc-vector-store-tools` | The `knowledge` tool group: `vector_upsert`, `vector_search`, `vector_delete_file`, … | Jackson |

### `vectorstore/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-vector-store` | The embedding index (`EmbeddingIndex`: chunks by entity, similarity search) and its implementation on the heap, with or without files. | Jackson |
| `mc-vector-store-pgvector` | The index in one pgvector table (`PgEmbeddingIndex`). | PostgreSQL driver |

See [Vector store & file store](./vector-store.md).

### `management/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-management-bundle` | Entry bundle, no code: see [above](#dependencies--one-per-use-case). | — |
| `mc-agent-mcp-bundle` | Add-on bundle for MCP servers, no code: see [above](#dependencies--one-per-use-case). | — |
| `mc-agent-management-api` | What a screen or an operator does beside running turns: `AgentManagement`, `SessionManagement`, `ManagementRuntime` with users and namespaces, and `in(scope)`, a `ScopedManagement` that works in one namespace for one user; `ManagedSessionHandle`, a session handle that keeps its scope. | — |
| `mc-agent-management` | That API on stores (`ManagementPlugin`), `DirectoryPlugin`, `SkillSourcePlugin`, `AgentJson`. | Jackson |
| `mc-agent-management-builder` | `ManagementRuntimeBuilder`: one installation for a Java program, on files — see [Embedding](./embedding.md). | — |
| `mc-agent-management-file` | Stored agents on files. | Jackson |
| `mc-agent-management-pg` | Stored agents on Postgres. | — |
| `mc-agent-management-initialdata` | The bundled agents, skills and LLM configs read from `initial-data/`, and a record's difference from its seed. | Jackson |
| `mc-agent-management-skill` | Stored [skills](./skills.md), their repository port and the store in memory. | — |
| `mc-agent-management-skill-file` | The skills on files. | Jackson |
| `mc-agent-management-skill-pg` | The skills on Postgres. | — |
| `mc-agent-migration` | Migrations of stored data as Java classes, run once per namespace and logged. | Jackson |
| `mc-agent-migration-pg` | The migration log and the earlier runtime's tables on Postgres. | — |
| `mc-user-api` | Users and their API tokens: `UserService`, `ApiTokenService`, `NotificationService`, `UserToolService`. | — |
| `mc-user` | The services, the stores in memory, the users' plugin. | — |
| `mc-user-file` | The user stores on files (`FileUserPlugin`). | Jackson |
| `mc-user-pg` | The user stores on Postgres. | — |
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
| `mc-agent-protocol` | The protocol vocabulary: `Response`, `Item`, `Conversation`, events and commands. | — |
| `mc-agent-protocol-runtime` | The protocol on the runtime: a response is a turn, a session a managed session. | Jackson |
| `mc-agent-protocol-openai` | The protocol against the OpenAI Responses and Conversations API. | Jackson |
| `mc-agent-command-app` | `mc`, the runtime as a shell command — see [CLI](./cli.md#mc-the-runtime-as-a-shell-command). An application. | Jackson, SLF4J Simple |
| `mc-agent-seeds` | Resources only: the [initial data](./initial-data.md) the CLI and the Admin UI ship. | — |

### `platform/spring/`

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-agent-starter-bundle` | Entry bundle, no code: see [above](#dependencies--one-per-use-case). | — |
| `mc-agent-starter-session` | The one runtime of a Spring Boot application, built with `ManagementRuntimeBuilder` from the `mindconnect.*` properties — see [Embedding](./embedding.md#the-same-runtime-in-spring-boot). The stores on files and in memory; Pebble and JTokkit where the application has them (the bundle does). | Spring Boot; Pebble, JTokkit optional |
| `mc-agent-starter-file` | `mindconnect.persistence=file`, the default: the installation-wide stores on files. | Spring Boot |
| `mc-agent-starter-postgres` | `mindconnect.persistence=postgres`: the pooled `DataSource`, the same stores on Postgres and the turns' task queue there (`mindconnect.task-queue.persistence=postgres`). | Spring Boot, HikariCP, PostgreSQL driver |
| `mc-agent-starter-namespace` | The scope every store routes by and the namespaces' plugin. | Spring Boot, Spring Web, Jackson |
| `mc-agent-starter-registry` | The registry for a server. | Spring Boot |
| `mc-agent-starter-extension` | The extensions of an installation. | Spring Boot, Jackson |
| `mc-agent-starter-workflow` | Workflows for a server, wired to the runtime. | Spring Boot |
| `mc-agent-starter-mcp` | The MCP gateway for a server: file or Postgres stores, bundled registrations, catalog. | Spring Boot |
| `mc-agent-starter-virtual-env` | The virtual environment server's tools for a server, with the endpoint for the on-behalf tokens' key. | Spring Boot |
| `mc-agent-starter-scripted-model` | The LLM provider `scripted` for a server under test: the user message scripts what the "model" does — tool calls, sub-agents, streamed or held answers, provider errors — and no model is asked. Off unless `mindconnect.llm.scripted.enabled=true`; in no distribution. | Spring Boot, Jackson |
| `mc-agent-security` | Login and API-token security for both applications. | Spring Security, OAuth2 resource server |
| `mc-agent-api-rest` | The [REST API](./rest-api.md) as a library. | Spring Web, springdoc, Jackson, OkHttp |
| `mc-agent-api-responses-rest` | The OpenAI Responses API shape over the runtime. | Spring Web |
| `mc-agent-admin-ui-rest` | The [Admin UI](./admin-ui/index.md) as a library: UiNode JSON under `/admin/api/**`, pages, components, SPA assets. | Spring Web, Spring Security, OAuth2 client, Jackson, OkHttp |
| `mc-agent-chat-ui-rest` | The chat screens, embedded by the Admin UI. | Spring Web, Spring Security, OAuth2 client, Jackson |
| `mc-agent-registry-admin-ui-rest` | The *Registry* screen. | Spring Web MVC |
| `mc-mcp-gateway-admin-ui-rest` | The *MCP Servers* screen. | Spring Web MVC, Jackson |
| `mc-agent-api-app` | Application: the agent server, REST and SSE. | Spring Boot, Jackson, OkHttp |
| `mc-agent-admin-ui-app` | Application: the Admin UI, port 9090. | Spring Boot, Spring Security, OAuth2 client |
| `mc-agent-cli` | Application: the terminal chat client in one JVM ([CLI](./cli.md)). Not in the BOM. | Spring Boot |
| `mc-agent-smoke-tests` | Tests only: the Admin UI app started on the scripted model and driven over HTTP and Server-Sent Events, as a client sees it. Not in the BOM, not published. | — |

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
| `mc-extension-demo` | The worked example of an [extension](./admin-ui/extensions.md). |

## From the other areas

The agents area builds on modules of the other areas; the bundles bring the ones
a program needs.

| Module | What it holds | Brings |
|--------|---------------|--------|
| `mc-llm-model-api` | What a model implements (chat, embedding, transcription), on the JDK alone. | — |
| `mc-llm-model-standard` | Our models: OpenAI, Azure OpenAI, OpenAI-compatible servers, Claude, Gemini. | OkHttp, Jackson |
| `mc-llm-gateway-api` | Calling a model by its config's name: `LlmChatGateway` and its siblings — see [LLM gateway](./llm-gateway.md). | — |
| `mc-llm-gateway` | The gateway: routing by config name, aliases, fallbacks, retry and throttling. | — |
| `mc-llm-builder` | `LlmGatewayBuilder`, the gateway without wiring it by hand. | Jackson |
| `mc-llm-management-api`, `mc-llm-management-file`, `mc-llm-management-pg` | LLM configs and prices: the API, on files, on Postgres. | Jackson (`-file`) |
| `mc-file-store-api`, `mc-file-store`, `mc-file-store-file`, `mc-file-store-pg` | The file store of uploads: the ports and `FileStoreBackend` SPI, the backend picked by type, on the filesystem, on Postgres. | Jackson (`-file`), PostgreSQL driver (`-pg`) |
| `mc-task-queue`, `mc-task-queue-file` | The task queue turns run on, and its stores on files. | Jackson (`-file`) |
| `mc-file-repo`, `mc-jdbc` | The document store on files and the JDBC helper the `-file` and `-pg` adapters build on. | Jackson |
