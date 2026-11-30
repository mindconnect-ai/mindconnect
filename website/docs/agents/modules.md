---
title: Modules
sidebar_position: 5
---

# Modules

The agents area is split into small modules along a core/adapter seam: `-core`
modules carry the domain and ports (light, no storage/HTTP), their siblings
carry the implementations.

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
            <version>${mindconnect.version}</version>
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
| `mc-agent-starter-bundle` | A Spring Boot application | The session starter with the stores on files (`mc-agent-starter-session`, `mc-agent-starter-file`), the built-in file, bash and web tools, the tools of MCP servers with the gateway's starter. |
| `mc-agent-mcp-bundle` | Add-on: MCP servers, beside `mc-agent-bundle` or `mc-agent-management-bundle` | `McpServer` for a loop; `McpGatewayPlugin` with its registrations on files (`FileMcpStorePlugin`), the tool registry, and the users' own tools on files that switch a server on per user. |

What stays one module, added by itself where it is wanted: `mc-agent-local`
(`LocalSessionRuntimeBuilder`, one person on one machine, beside
`mc-agent-bundle`), the other tools (`mc-agent-tools-document`,
`mc-agent-tools-code`, `mc-agent-tools-web-browser`, …) and, in a Spring Boot
application, the starters for Postgres, namespaces, the agent registry,
extensions, workflows and the virtual environment (`mc-agent-starter-postgres`,
`mc-agent-starter-namespace`, `mc-agent-starter-registry`,
`mc-agent-starter-extension`, `mc-agent-starter-workflow`,
`mc-agent-starter-virtual-env`).

## `core/` — runtime & gateway

| Module | Purpose |
|--------|---------|
| `mc-agent-loop-api` | The agent loop's API: the message type a turn is made of, the loop and round it runs, an agent (`AgentDefinition`), skills (`SkillDefinition`, `FrontMatter`), approval rules (`PermissionRule`), and the ports storage, the model, the tools on offer (`ToolResolver`), skills (`SkillResolver`), agents (`AgentResolver`) and tool execution sit behind; nothing but the JDK. |
| `mc-agent-loop` | The agent loop on its own: one turn as rounds of asking the model and advancing tool calls, over `mc-agent-loop-api`; what an agent can do beyond its own tools, for the bare loop and the session alike — skills (`SkillToolResolver`), asking the user (`AskUserTool`), approval rules (`PermissionRule`, carried out by `SynchronousToolExecutor`), sub-agents (`SubAgentToolResolver` with `run_agent`, `run_agents`, `list_agents`) —, readers of a directory of `SKILL.md` files and of agent files (`DirectorySkillResolver`, `DirectoryAgentResolver`), and the loop that runs a sub-agent's task in a conversation of its own (`LoopAgentRunner`); nothing but the JDK and SLF4J. |
| `mc-agent-loop-builder` | `AgentLoopBuilder`, the one way to put a loop together: a model, instructions or an agent, tools, skills, sub-agents and rules, the agent taking its share; with the model of a config, our tool plugins and MCP servers taken from optional modules (`mc-agent-loop-llm` with `mc-llm-builder`, `mc-agent-loop-tools`, `mc-agent-tools-mcp`) when the program adds them. What it builds is the `AgentLoop` port, which closes what was made for it. |
| `mc-agent-loop-pebble` | The loop's prompt renderer on Pebble (`PebblePromptRenderer`, `PebblePromptPlugin`), apart so that a program that takes its instructions as written carries no template engine. |
| `mc-agent-loop-llm` | The one model on the LLM gateway, for the loop and the session: `LlmChatModelGateway`, the `ModelGateway` of `mc-agent-loop-api`, on an `LlmChatGateway`, either the routing gateway by config name or `SingleConfigLlmChatGateway` for one chat model with the config in hand. |
| `mc-agent-loop-tool-annotation` | Annotated Java methods as loop tools: `@ToolMethod`, `@ToolParameter` and `MethodToolResolver.of(object)`, the schema taken from the signature. Depends on the loop's API only. |
| `mc-agent-loop-tools` | The loop's tools from a tool registry: `ToolRegistryResolver` offers the tools of a tool registry that a filter lets through, made for nobody in particular, since the loop has no caller. |
| `mc-agent-session-api` | The runtime's API and nothing else: the services a program opens sessions and submits turns with (`SessionService`, `TurnService`), the ports agents, tools, skills, sub-agents, guards, the model and the session store sit behind, and the hook points capabilities attach to. |
| `mc-agent-plugin-toolregistry` | A session's tools from a tool registry: `SessionToolRegistryResolver` offers an agent the registry's tools its bindings name and a filter lets through, for the session's user and one working directory. |
| `mc-agent-plugins-standard` | What a runtime can leave out, each a plugin of its own: [memory](./memory.md), attachments, tool results, reviewers, session titles, the date and time in the instructions (`DateTimePlugin`). Skills, tool search, sub-agents, guards and permissions are part of the session core, `mc-agent-session`. None knows the engine, so each can be left out or replaced. |
| `mc-agent-management-api` | What a user interface or an operator does beside running turns: agents (`AgentManagement`) and sessions (`SessionManagement`) — list, rename, move, delete, read what was said — and `ManagementRuntime`, which adds the users, their own tools, the namespaces and `runIn(scope, …)`. Interfaces and values only. |
| `mc-agent-management-skill`, `mc-agent-management-skill-file` | Stored skills (management): the domain type, its repository port and the store in memory; the store on files apart. |
| `mc-agent-plugin-llmtrace`, `mc-agent-plugin-llmtrace-file` | LLM call traces (session level): the domain types, the listener that records them per turn, the repository port and the store in memory; the store on files apart. |
| `mc-agent-tool-file` | The operator's tool settings on files, one JSON document per namespace. |
| `mc-file-store-core` | The file store's ports: `FileStore`, `StoredFile`, the `FileStoreBackend` SPI. |
| `mc-llm-gateway-core` | The [gateway's](./llm-gateway.md) core: chat/streaming types and the ports (`LlmChatGateway`, `LlmChatModel`, `LlmConfigRepository`) — light enough to be a compile dependency of anything. |
| `mc-llm-gateway` | The gateway implementation: provider adapters, routing, retry/throttle decorators; as plugins, the stored configurations (`LlmRepositoryPlugin`) and the gateways over them (`LlmGatewayPlugin`). |
| `mc-file-store` | The filesystem backend of the file store. |
| `mc-agent-tool-api` | How a tool is bound: `ToolFactory`, `MultiToolProvider`, `ToolRegistry`, `ToolEnvironment`; a tool is the loop's `Tool` — the module a tool depends on; see [creating a tool](./creating-a-tool.md). |
| `mc-agent-tool` | The implementation of those ports: the ServiceLoader registry `SpiToolRegistry`, the configured and overlay registries, `MapToolEnvironment`, `LocalWorkspaceFiles`. |

## `platform/mc-agent-protocol*` — the protocol a client talks to an agent with

Plain Java, no Spring: these modules lie directly under `platform/`.

| Module | Purpose |
|--------|---------|
| `mc-agent-protocol` | The protocol vocabulary: `Response`, `Item`, `Conversation`, events and commands — pure types, zero runtime dependencies. |
| `mc-agent-protocol-runtime` | The protocol surface implemented on the runtime: a response is a turn, a session a managed session, a conversation the messages of one. |
| `mc-agent-protocol-openai` | The same surface implemented against the real OpenAI Responses + Conversations API. |

## `tools/core/` — the built-in tool providers

| Module | Purpose |
|--------|---------|
| `mc-agent-tools` | Lightweight built-ins: filesystem, workspace, bash. |
| `mc-agent-tools-code` | `code_execute` — snippets in disposable docker/podman containers. |
| `mc-agent-tools-document` | PDF/Word/text tools via Tika + PDFBox + POI. |
| `mc-agent-tools-web` | HTTP fetch, web search, HTML-to-Markdown; a PDF or Word page is read through a `DocumentTextReader` where `mc-agent-tools-document` is present. |
| `mc-agent-tools-web-browser` | Headless-Chromium fetching (Playwright) for JS-rendered sites — separate module because of the ~150 MB Chromium download. |
| `mc-agent-tools-workflow` | Persisted workflows as agent tools — one tool per workflow, parameters from its input schema. |
| `mc-agent-tools-virtual-env` | File tools, `bash` and `code_execute` on a virtual environment server instead of this machine, without Spring: `VirtualEnvPlugin` with its settings (`mindconnect.virtual-env.client.url`, `.issuer`, …). |
| `mc-agent-starter-virtual-env` | (in `platform/spring/`) The same for a Spring Boot server, under the same property keys, with the endpoint that serves the key of the on-behalf tokens. |

## `tools/vector/` — the knowledge tools

| Module | Purpose |
|--------|---------|
| `mc-vector-store-tools` | The `knowledge` tool group: `vector_upsert/search/delete_file/ingest_file` over the stores in `vectorstore/` |

## `tools/mcp/` — MCP servers as registered tools

| Module | Purpose |
|--------|---------|
| `mc-mcp-gateway-api` | Contracts: `McpGateway`, `McpRegistryAdmin`, `McpCatalog` (`port.in`), `McpServerRepository`, `McpDiscoveryStore`, `McpStoreFactory` (`port.out`), `McpServerRegistration`, `McpTarget`, `McpServerId` (`domain`). |
| `mc-mcp-gateway` | The in-process gateway, without Spring: registrations and discovery cache on disk or in memory, Docker MCP catalog, `McpGatewayPlugin` and `FileMcpStorePlugin`. |
| `mc-agent-starter-mcp` | (in `platform/spring/`) The gateway's Spring Boot auto-configuration: file or Postgres stores, bundled registrations, catalog, start policy. |
| `mc-mcp-proxy` | One server over stdio or streamable HTTP, on the official MCP Java SDK. |
| `mc-agent-tools-mcp` | The `MultiToolProvider` that exposes every registered server's tools as agent tools. |

## `vectorstore/` — the knowledge layer

| Module | Purpose |
|--------|---------|
| `mc-vector-store` | Vector-store SPI + built-in file-persisted `memory` backend |
| `mc-vector-store-pgvector` | pgvector backend (one table per store, HNSW index) |

See [vector store & file store](./vector-store.md).

## `adapter/` — the ports on Postgres

| Module | Purpose |
|--------|---------|
| `postgres/mc-llm-gateway-pg` | `LlmConfigRepository` on Postgres. |
| `session/mc-agent-session-pg`, `management/mc-agent-management-pg` | The session repository and the agent repository on Postgres — a JSONB document per session and per agent. |
| `management/mc-agent-management-skill-pg`, `session/mc-agent-plugin-llmtrace-pg`, `postgres/mc-agent-tools-todo-pg`, `postgres/mc-agent-tools-usermemory-pg` | Skills, LLM call traces, todo lists and the users' memory on Postgres. |
| `postgres/mc-file-store-pg` | `FileStore` on Postgres — uploads as `bytea` rows; also the `postgres` backend of the SPI. |

All of them build on `common/mc-jdbc`, a tiny JDBC helper (JSONB document
tables, typed rows, transactions — no ORM). See [Persistence](./persistence.md#postgres).

## `platform/spring/mc-agent-starter-*` — Spring Boot starters

| Module | Purpose |
|--------|---------|
| `mc-agent-starter-session` | Builds the one runtime of a Spring Boot application with `ManagementRuntimeBuilder`, on a plugin registry of its own, from the `mindconnect.*` properties, and hands the runtime, the registry and the registry's services out as beans; the namespace starter supplies the scope, the application adds `Plugin` beans. See [Embedding](./embedding.md#the-same-runtime-in-spring-boot). |
| `mc-agent-starter-file` | What is installation-wide and not the runtime's on files, the default: users, API tokens, credentials. The runtime's own stores come from the runtime starter (`mindconnect.persistence=file`). |
| `mc-agent-starter-postgres` | `mindconnect.persistence=postgres`: the pooled `DataSource` and the same installation-wide stores on Postgres; the runtime starter builds the runtime's stores on that database. |
| `mc-agent-starter-registry` | The registry for a server: the store of configured registries (file or Postgres, seeded from `initial-data/registries/` and `mindconnect.registry.default-source`), the GitHub client, the installers and the `RegistryService`. |
| `mc-agent-starter-extension` | The extensions of an installation: the manifests on the classpath, the start-up audit, a namespace's and a brand's decisions (file or Postgres), the `ExtensionService`. |
| `mc-agent-starter-workflow` | Workflows for a server: the workflow stores in the namespace of the call (file or Postgres), the admin's runs in the request's namespace and for its user, the agent-call and tool-call steps wired to the runtime. |

An app has both persistence starters on the classpath; the property picks.

## `core/`, `client/` & `demo/` — the runtime, assembled

| Module | Purpose |
|--------|---------|
| `session/mc-agent-session` | What the runtime API does whatever runs the turns: sessions opened, changed and forked over the session store, their events handed to whoever listens, a turn accepted before it runs, and the parts one turn's agent loop is put together from; the core capabilities as plugins — skills, tool search, sub-agents, input and output guards, permissions — over the ports in `mc-agent-session-api`. Runs no turn itself. |
| `session/mc-agent-session-taskqueue` | Runs turns: the runtime API's services on the task queue, with the agent loop turning inside each turn task. A turn is a task, each tool call a child task. Installed as `TaskQueuePlugin`; its one foreign dependency is the task queue. |
| `session/mc-agent-session-file` | The session repositories on files, through `mc-file-repo`: a session as a JSON document, its messages as a record log (`FileSessionRepositoryPlugin`). The repositories in memory and the store over them (`DefaultSessionStore`) are in `mc-agent-session`. |
| `session/mc-agent-plugin-llm` | The bridge from the LLM gateway to the loop's model port, as `ModelGatewayPlugin`: the model port over the chat gateway in the registry, a model resolved to its stored configuration where there are configurations; the bridge itself lives in `mc-agent-loop-llm`, the gateways are `LlmGatewayPlugin`'s in `mc-llm-gateway`. No adapter of its own, no engine. Prompts are rendered with Pebble only where a host names `mc-agent-loop-pebble` (`PebblePromptRenderer`). |
| `session/mc-agent-plugin-filestore` | The files of an installation as `FileStorePlugin`: the store uploads go into, the vector stores, and the reader that hands a model the bytes of a file. |
| `session/mc-agent-plugin-jtokkit` | Token counts from jtokkit instead of an estimate (`JtokkitTokenizerPlugin`). |
| `management/mc-agent-management` | The management API on stores — sessions on the session repository of `mc-agent-session`, agents on a repository of their own — as `ManagementPlugin`; `DirectoryPlugin` for where sessions work (homes, working-directory roots); `SkillSourcePlugin` for the stored skills below the skill files; `AgentJson` for an agent as a file. |
| `session/mc-agent-session-directory` | What a session finds in the user's home and its working directory, as adapters of the session's ports: `DirectoryPromptPlugin` (`AGENTS.md`), `SkillFilePlugin` (`SKILL.md` files), `ProjectAgentPlugin` and `UserAgentPlugin` (agents as sub-agents), `SettingsFilePlugin` (`settings.json`: permission rules, the model, "always" approvals; a project's file may only narrow). |
| `session/mc-agent-session-builder` | The runtime for a Java program: one dependency and one builder, `SessionRuntimeBuilder`, that put the engine and the default capabilities together and build the runtime API's `SessionRuntime` — see [Embedding](./embedding.md). |
| `management/mc-agent-management-builder` | One installation for a Java program: `ManagementRuntimeBuilder` (sessions, agents, skills, users, namespaces and each user's own tools on files, the management, the tool registry and the built-in tools; one runtime for many namespaces through `runIn(scope, …)`; the directory adapters switched on by name), building the management API's `ManagementRuntime`; the Spring starter builds its runtime with it, its own services and stores handed in — see [Embedding](./embedding.md). |
| `platform/mc-agent-local` | `LocalSessionRuntimeBuilder`: a `SessionRuntime` for one person on one machine, everything under one home (`~/.mindconnect`): sessions on files, the directory adapters, the built-in tools; no management — see [Embedding](./embedding.md). |
| `platform/mc-agent-command-app` | `mc`, the runtime as a shell command: one command per process with a result and an exit code a script branches on; a turn that waits for an approval or an answer is answered by the next call. Built on `ManagementRuntimeBuilder` with its file stores under `~/.mindconnect`; no Spring — see [CLI](./cli.md#mc-the-runtime-as-a-shell-command). |
| `demo/mc-agent-loop-demo`, `demo/mc-agent-loop-tools-demo`, `demo/mc-agent-mcp-demo` | Runnable examples of the bare agent loop on `AgentLoopBuilder`: a tool from an annotated method, an image, approvals, a question to the user, skills, sub-agents, the shipped tools and MCP servers. |
| `demo/mc-agent-session-demo` | Runnable examples of sessions on `SessionRuntimeBuilder`: approvals, skills, sub-agents, steering and follow-ups, guards, hooks (a guard on bash commands among them), streaming, sessions kept on files across a restart, and the same agent on the loop and in a session. |
| `demo/mc-agent-local-demo` | Runnable examples on `LocalSessionRuntimeBuilder`: a coding agent in a project directory with the home's and the project's instructions, skills and agents, and several sessions of one user heard through one subscription. |
| `demo/mc-agent-management-demo` | Runnable examples on `ManagementRuntimeBuilder`: a tool switched on for one user alone and kept across a restart (`UserToolDemo`), agents of the same name that differ per namespace in one runtime (`NamespaceDemo`), a session that follows its stored agent's change (`StoredAgentDemo`), stored agents as sub-agents in the foreground and in the background (`ManagedSubAgentDemo`), and a user's session list with what each session waits for, answered by session (`SessionManagementDemo`). |
| `demo/mc-extension-demo` | The worked example of an [extension](./admin-ui/extensions.md): tools, a plugin, a page and seeds in one jar. |

## `server/` — what runs

`platform/` is delivery only. Spring lives in `platform/spring/` and nowhere else under
`agents/`: the Spring Boot applications, the REST and UI libraries they embed, security, the
Spring CLI and the starters, one flat folder per module. The Spring-free delivery modules (the
protocol, `mc-agent-local` and `mc-agent-command-app`) lie directly under `platform/`. The installation around the runtime (users,
namespaces, credentials, registries and extensions) is product core and lives in `management/`.

| Module | Purpose |
|--------|---------|
| `platform/spring/mc-agent-api-app` | Agent server (REST, streaming via SSE) — embeds `mc-agent-api-rest` |
| `platform/spring/mc-agent-admin-ui-app` | Admin UI Spring Boot application |
| `platform/spring/mc-agent-api-rest` | The REST controllers and DTOs as a library (no Boot main) |
| `platform/spring/mc-agent-api-responses-rest` | The OpenAI Responses API shape over the runtime |
| `platform/spring/mc-agent-admin-ui-rest` | The [Admin UI](./admin-ui/index.md) itself as an embeddable library: controllers serving UiNode JSON under `/admin/api/**`, pages, components, SPA assets |
| `platform/spring/mc-agent-chat-ui-rest` | The chat screens, embedded by the admin UI |
| `platform/spring/mc-agent-registry-admin-ui-rest` | The *Registry* screen, embedded by the admin UI. |
| `platform/spring/mc-mcp-gateway-admin-ui-rest` | The *MCP Servers* screen, embedded by the admin UI. |
| `platform/spring/mc-agent-security` | Login and API-token security shared by both applications. |

## `management/` — the product core

The product core, plain Java without Spring: stored agents and sessions, skills, migration, and
the installation around them — users, namespaces, credentials, extensions and the registry —
each with its file and Postgres adapters beside it. `platform/` only delivers it: the protocol,
REST, the screens, security, the CLI, the starters and the apps.

| Module | Purpose |
|--------|---------|
| `management/mc-user-api` / `mc-user` / `mc-user-file` / `mc-user-pg` | The users of an installation and their API tokens: domain and ports (`UserService`, `ApiTokenService`, `NotificationService`, `UserToolService`) / the services, the stores in memory and the users' plugin / the stores on files / on Postgres. |
| `management/mc-namespace-api` / `mc-namespace` / `mc-namespace-file` / `mc-namespace-pg` | The namespaces of an installation and who belongs to them: domain and ports (`NamespaceService`) / the service, the store in memory and the namespaces' plugin / the store on files / on Postgres. |
| `management/mc-credentials-api` / `mc-credentials` / `mc-credentials-file` / `mc-credentials-pg` | A user's connections to external services, OAuth2 tokens and API keys encrypted at rest: domain and ports (`ConnectionService`) / the service, OAuth with auto-refresh and the registrations modules bring, the stores in memory and the credentials' plugin (`CredentialsPlugin`) / the stores on files / on Postgres, each with its plugin. |
| `management/mc-agent-registry-api` / `mc-agent-registry` | Importing LLM configs, agents, workflows and packages from a registry, a GitHub project with an index: domain and ports (`RegistryService`) / the import service and the installers for LLM configs, agents and skills.; the core plugin (`RegistryPlugin`), with a plugin per store, seed and client beside it. |
| `management/mc-agent-registry-github` / `-file` / `-pg` / `-initialdata` | The registry's adapters: the GitHub client; the store of configured registries on files and on Postgres; the registries an installation starts with, from initial data. |
| `management/mc-agent-management-initialdata` | The bundled agents, skills and LLM configs read from `initial-data/` (`SeedReader`), and the field-by-field difference between a stored record and its seed with the API key masked (`FieldChange`, `AgentFieldMapper`) — what the CLI and the Admin UI's seeding and Migrations screen share. |
| `management/mc-agent-registry-workflow` | The registry's workflow installer, a module of its own so the registry does not drag in the workflow engine. |
| `management/mc-extension-api` / `mc-extension` / `mc-extension-file` / `mc-extension-pg` | What an extension is (manifest, API routes, menu contributions, content per namespace): domain and ports (`ExtensionService`) / the service, the classpath loader and audit, the stores in memory and the extensions' plugin / the stores on files / on Postgres. |

## `client/`

| Module | Purpose |
|--------|---------|
| `mc-agent-cli` | Terminal REPL client — wires the whole platform in a single JVM ([CLI docs](./cli.md)) |
| `platform/mc-agent-seeds` | Resources only: the [initial data](./initial-data.md) the CLI and the Admin UI both ship — the agents, LLM configs, skills and the MCP servers under `initial-data/`. |
