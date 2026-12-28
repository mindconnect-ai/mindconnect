# Architecture as it is

What an agent or a contributor cannot read off the code in one module: how the
areas relate, where the seams run, and the patterns that have a name here. The
rules the build enforces on this structure are the ArchUnit rules D1 and D2
(see [conventions.md](conventions.md), "What the build checks"); the decisions behind it are in
[../decisions/](../decisions/).

## Areas

Seven areas plus one shared parent POM and the BOM. `common/` is shared, and every
area but `agents/` works without `agents/`. `workflow` is a
small workflow engine that embeds as a library, `taskqueue` a dependency-free
task queue, `llm` the LLM gateway and its configs, `filestore` the uploads,
`conversation` the conversations between people and bots, `agents` the agent
platform, which builds on the others. The server-driven UI framework lives
in its own repository, [mindconnect-ai/mc-semantic-ui](https://github.com/mindconnect-ai/mc-semantic-ui),
and is consumed as published artifacts (`semantic-ui.version` in `mc-bom/pom.xml`, which manages them).

Each area has its own README; read it before working there:
[agents](../../agents/README.md), [workflow](../../workflow/README.md),
[taskqueue](../../taskqueue/README.md), [llm](../../llm/README.md),
[filestore](../../filestore/README.md), [conversation](../../conversation/README.md),
[common](../../common/README.md).

## Repository layout

The root `pom.xml` is an aggregator that lists every published module once; Maven orders them by
their dependencies.

- **`mc-java-parent/`** — the one repo-wide parent POM (install first; base
  Java 21 config, plugin management, Lombok, Spring Boot BOM, the Maven Central
  `release` profile). Each area's own parent lives inside that area
  (`agents/mc-agents-parent`, `workflow/mc-workflow-parent`) so an area can
  move to its own repo wholesale.

- **`mc-bom/`** — the one list of the versions of mindconnect's own modules. Programs import it;
  the area parents import it too, so a module states a mindconnect dependency without a version.
  An area reactor (`agents/pom.xml`, `workflow/pom.xml`) lists it as a module for that reason.

- **`common/`** — shared, dependency-light libraries
  - `mc-common`: domain primitives and shared types
  - `mc-schema`: typed model of the JSON-Schema subset used for tool signatures and workflow params
  - `mc-pathaccessor`: navigate / read / write nested object & JSON paths
  - `mc-script-mini`: minimal embeddable script runner (MiniScript)
  - `mc-initial-data`: seed an app from bundled entries on first run (plain Java, SLF4J only)
  - `mc-initial-data-spring`: a Spring resource pattern (`classpath*:…/*.json`) as those
    entries, for the starters and apps that configure one
  - `mc-shared-lock` (+ `-file`, `-pg`): `SharedLockStore`, leased and token-checked mutual
    exclusion between processes and nodes — in memory, on a directory (OS file lock, one machine),
    on Postgres (compare-and-set on the database clock); used by no other module yet

- **`taskqueue/`** — dependency-free task queue (virtual-thread workers,
  suspend/resume, retries, cron scheduling); the agents sub-agent engine runs on it
  - `mc-task-queue`: core — ports + local implementation, plus the channel (observation) package
  - `mc-task-queue-schedule`: cron addon
  - `mc-task-queue-jdbc`: Postgres-backed stores (SKIP LOCKED claims, leases)
  - `mc-task-queue-file`: file-backed stores, a JSON file per task and per shared-state id, one process
    per directory (lock file); the in-memory store's transitions, written through
  - `mc-taskqueue-demo-app`, `mc-taskqueue-cluster-demo`: runnable demos
  - `mc-webscraper`: web scraping and content extraction (jsoup + Playwright backends), what the demos scrape with

- **`workflow/`** — small, fast workflow engine, embeddable as a library into any Java app
  (steps, control flow, scoped variables, MiniScript/SpEL)
  - `mc-workflow`: core engine
  - `mc-workflow-code-{beanshell,javascript,groovy,jython}`: per-language script steps
  - `mc-workflow-jackson`: JSON (de)serialization of definitions
  - `mc-workflow-persistence`: pause / resume workflow instances
  - `mc-workflow-step-form`: a halt step that carries a semantic-ui form
  - `mc-workflow-dsl-puml`: build workflows from PlantUML
  - `mc-workflow-admin-service`, `mc-workflow-admin-ui-service`: the workflow admin's operations and its screens, framework-free
  - `mc-workflow-admin-rest`, `mc-workflow-admin-app`: the workflow admin on Spring (beans + REST API) + standalone app
  - `mc-workflow-ui-diagram`: diagram view of a workflow
  - `mc-workflow-spi-lookup`, `mc-workflow-test`: pluggable-step lookup, test fixtures

- **`agents/`** — the agentic runtime (the centerpiece), split along a
  directory per level — `shared/`, `loop/`, `session/`, `tools/`, `management/`, `platform/`
  (Spring only in `platform/spring/`, Quarkus only in `platform/quarkus/`), `demo/`, and `vectorstore/` beside them; `-api` modules
  carry domain + ports, a module's `-file` and `-pg` adapters lie beside it. Every module, one
  line each: `website/docs/agents/modules.md`
  - `mc-agents-parent/` — the area parent POM
  - the libraries (no runnable apps), in `shared/`, `session/`, `tools/core/` and the areas
    `llm/` and `filestore/`
    - `mc-agent-domain`: the area's shared ids, package `ai.mindconnect.agent` —
      `EntityId`, `UserId`, `AgentId` and `SessionId`, nothing else: the tool SPI, the
      runtime API (`mc-agent-session-api`) and the management API name a session, a user and
      an agent by these, so nothing converts between them. Depends on `jackson-annotations` only. A
      type is admitted only when two modules that do not depend on each other need it; every
      other id record (`ConversationId`, `MessageId`, `LlmConfigId`, `FileId`, `ToolBindingId`,
      …) lives in the module that owns its entity. Every entity is addressed by such a record
      — `record XId(String value) implements EntityId` — never by a bare `UUID` or `String`;
      in JSON an id is its plain value. Ids, domain objects, ports and services carry no
      namespace. `mc-agent-scope` (package `ai.mindconnect.agent.scope`) says who works where:
      `Namespace`, `Scope`, `ScopeSupplier`, and `NamespaceMap` for stores that keep their data
      in memory. Persistence adapters (File, Pg, the file-store backends, the vector-store repositories) and
      the runtime take the `ScopeSupplier` in their constructor and ask it on every call for the namespace to
      work in — one adapter serves every namespace (`Scope` =
      namespace + optional `UserId` + host attributes; one `ThreadBoundScopeSupplier` per runtime: a library or a
      local installation has a home scope (`ScopeSupplier.withHome`), a server is `ScopeSupplier.strict()` and binds per request, and a queued task runs in its submitter's scope via `CallerBoundWorker`;
      `mindconnect.namespace` is only the fallback while not every entry point binds). Work a
      namespace needs once per process — the Admin UI's seeding of `initial-data/**` into every
      namespace, see `NamespaceSeeding` — is a `NamespaceFirstUse` (`mc-agent-scope`)
      registered with `ThreadBoundScopeSupplier.onBind`, so requests, tasks and start-up routines all
      trigger it
    - `mc-agent-session-api` / `mc-agent-session` (packages `ai.mindconnect.agent.session.domain`, `…port.in`, `…port.out` /
      `ai.mindconnect.agent.session.service`, `ai.mindconnect.agent.plugin.*`): the session level — the
      runtime, a container (`SessionRuntime`), with the two services sessions and turns run through
      (`SessionService`, `TurnService`), the ports and the hook points (`SessionHook`) plugins
      attach to / the session service, the store over a session and a message repository, and the
      core plugins: skills, tool search, sub-agents, guards, permissions. `mc-agent-session-taskqueue`
      runs the turns on the task queue (`TaskQueuePlugin`), `mc-agent-session-taskqueue-file` keeps that
      queue on files (`FileTaskQueuePlugin`, used where `task-queue.persistence=file`, so turns survive a restart); `mc-agent-plugins-standard` holds the
      plugins a runtime can leave out — memory, prompt, trace, review, title, attachments, tool results
    - `mc-llm-model-api` / `mc-llm-model-standard` / `mc-llm-gateway` (in `llm/`): what a model implements, called with an endpoint and a resolved request, never a config / our chat, embedding and transcription models per provider / the gateways (one per kind), which route by config name and merge the config's defaults with the request's overrides once
    - `mc-llm-model-catalog` (in `llm/`): which models a provider serves, for the config form
    - `mc-file-store-api` / `mc-file-store` / `mc-file-store-file` (in `filestore/`): the runtime's
      uploads, id-addressed — the ports the runtime core depends on / the backend picked by type /
      the filesystem backend (Postgres: `filestore/mc-file-store-pg`)
    - `mc-agent-tool-api`: how a tool is bound — `ToolProvider`, `ToolRegistry`; a tool is
      the loop's `Tool` (`mc-agent-loop-api`);
      `WorkspaceFiles` / `WorkspaceProvider`: where file tools read and write and where `bash` runs
    - `mc-agent-tool`: the implementation of those ports — `SpiToolRegistry` (ServiceLoader), the
      configured and overlay registries, the tool decorators, `LocalWorkspaceFiles`
  - `tools/core/` — the built-in tool providers, each a module against `mc-agent-tool-api`
    - `mc-agent-tools*`: filesystem/bash, code, document, web, web-browser, workflow
    - `mc-agent-tools-virtual-env`: binds those tools to a virtual environment server over its REST API
      (workspace per chat, commands in its container, calls signed per user) when
      `mindconnect.virtual-env.client.url` is set (`VirtualEnvPlugin`; a Spring server gets it from
      `mc-agent-starter-virtual-env`); the server itself is not part of this repo
  - `tools/vector/` — `mc-agent-tools-vector`: the `vector_*` tools, against the
    `VectorStoreService` port of `vectorstore/`
  - `tools/office/` — a person's own things, one port per kind
    - `mc-mail-api`, `mc-mail`, `mc-mail-imap`, `mc-agent-tools-mail`:
      a person's mail. `MailStore` is the port and `MailProvider` the seam a kind
      of mailbox plugs into (ServiceLoader); IMAP is one, and a distribution that
      adds Outlook or Gmail adds a provider, not a tool. The tools name a mailbox
      `provider.key` or `all`, and every change (`mail_send`, `mail_delete`) is a
      tool of its own so a binding can make it ask for approval. `MailAccounts`
      (`mc-mail`) opens a user's mailbox through the providers
    - `mc-mail-views`: a list of mail as a thing with a name — `MailListView`
      (a folder, all inboxes, what an agent gathered) with a `ViewState` that is
      saved with it, `MailListViewFactory` as the seam for a new kind, a file
      `ViewStore`, and `CurrentView` for "what is on the screen"
    - `mc-mail-index`: the window index — the newest heads of every
      folder somebody looks at (`FolderWindow`: the pages looked at, nothing
      read ahead, in a file per user, account and folder), read through by
      the views and `mail_list`, written through by the actions, compared
      with the provider's top when older than two minutes. A search grows
      the window to 200 heads, runs over it and says how far it reached
      (`MailIndex.Coverage`);
      `everything=true` on `mail_list` asks the provider instead. No
      background sync yet — that is Concept 42, step 3
    - `mc-calendar-api`, `mc-calendar-caldav`,
      `mc-agent-tools-calendar`: the same shape for a person's calendar.
      `CalendarProvider` is the seam, CalDAV the open kind (its own card, its
      Test button, a small iCalendar reader/writer), and the tools name an
      account `provider.key` or `all`
  - `platform/mc-agent-protocol` (+ `-openai`, `-runtime`) — the protocol a client talks to an
    agent with: protocol vocabulary and backend adapters, no Spring
  - `tools/mcp/` — MCP servers as registered tools, split like the rest (contracts in `-api`)
    - `mc-mcp-gateway-api` / `mc-mcp-gateway`: gateway contracts and types / the in-process gateway
      without Spring (registrations on disk, discovery cache, Docker catalog, its plugins; Postgres:
      `tools/mcp/mc-mcp-gateway-pg`; Spring Boot wiring: `platform/spring/mc-agent-starter-mcp`)
    - `mc-mcp-proxy`: one server over stdio or streamable HTTP, on the MCP Java SDK
    - `mc-mcp-export-api` / `mc-mcp-export`: our own tools served over MCP, the other direction: an
      `McpExportDefinition` names the tools, `McpExportService` lists and calls them for a caller with
      no session and no question (decision [0013](../decisions/0013-mcp-export-definition.md)); the
      protocol is `McpExportJsonRpcAdapter` on parsed JSON, the route `platform/spring/mc-mcp-export-rest`;
      exports are changed through `McpExportAdmin`, which asks the access guard, and kept as files
      or in Postgres (`tools/mcp/mc-mcp-export-pg`)
    - `mc-agent-tools-mcp`: the `ToolProvider` exposing registered servers' tools
  - `vectorstore/` — the knowledge layer: named stores as member lists of entity refs over an
    `EmbeddingIndex` (one per namespace for everything with text, keyed by `EntityRef`).
    `mc-vector-store-api` (domain and ports: `VectorStoreService`, the `VectorStore` handle,
    `EmbeddingIndex`, the repositories), `mc-vector-store` (services, in-memory adapters,
    `VectorStorePlugin`, which picks the persistence from `persistence.vector-store.kind`),
    `mc-vector-store-file` (file adapters), `mc-vector-store-pgvector` (all Postgres:
    `PgEmbeddingIndex` in one `mc_embedding` table, the Pg repositories). Owners are `UserId`s
    of `mc-agent-domain`
  - the Postgres adapters lie beside their module in its level directory; the `mc-*-pg`
    modules store domain objects as JSONB documents via `common/mc-jdbc`
  - `platform/spring/mc-agent-starter-*` — Spring Boot starters: `mc-agent-starter-session` builds the runtime
    with `ManagementRuntimeBuilder` and exports its beans; `mc-agent-starter-file` (default) and
    `mc-agent-starter-postgres` bring the stores on files or in Postgres onto the class path, with
    users and tokens (`mindconnect.persistence.kind` picks; the stores choose themselves in the runtime); `mc-agent-starter-namespace` the per-request scope;
    `mc-agent-starter-registry` and `mc-agent-starter-extension` wire the registry and the
    extensions (the libraries under `management/` carry no Spring), and the namespace starter
    the gateway's purge of a deleted namespace, since it knows both; `mc-agent-starter-workflow`
    the workflow stores per namespace and the plugins and step invokers of
    `management/mc-agent-management-workflow` (that module and `mc-agent-tools-workflow` carry
    none either)
  - `session/mc-agent-session-builder` + `demo/mc-agent-session-demo` — the Spring-free
    builder and runnable examples. The builder installs the session level as plugins in
    one plugin registry: the turn service on the task queue, the default plugins (`SessionPluginList`)
    and what the program hands over in code; `without(Class)` leaves a default plugin out,
    `plugin(…)` adds one
  - `session/mc-agent-session-directory` — adapters of session ports to files in the user's home
    and the session's working directory: `AGENTS.md`, skill files, a project's and the user's
    agents, `settings.json`. An adapter lives on the level of the port it implements, so these
    are not management's; management adds only the stored skills below the files.
    `session/mc-agent-session-directory-builder` is the builder over them
    (`DirectorySessionRuntimeBuilder`, the session runtime for one machine, without management)
  - `management/` — the product core, plain Java without Spring: stored agents and sessions
    (`mc-agent-management-api` / `mc-agent-management` / `-file` / `-pg`), skills, migration, and
    the installation around them. Each area is cut like the session level: an `-api` module with
    domain and ports only (`…domain`, `…port.in`, `…port.out`), the service module with the
    services (`Default…` behind each inbound port), the stores in memory and the area's plugin
    (`…plugin`), and one adapter module per foreign dependency (`-file`, `-pg`, …) —
    `mc-user-api` / `mc-user` / `-file` / `-pg` (users and their API tokens), `mc-namespace-api` /
    `mc-namespace` / `-file` / `-pg` (namespaces and who belongs to them), `mc-credentials-api` /
    `mc-credentials` / `-file` / `-pg` (stored credentials, OAuth), `mc-agent-registry-api` /
    `mc-agent-registry` / `-github` / `-file` / `-pg` / `-initialdata` (importing from a registry,
    a GitHub project with an index; the workflow installer is `mc-agent-registry-workflow`, a
    module of its own so the registry does not drag in the engine), `mc-extension-api` /
    `mc-extension` / `-file` / `-pg` (what an extension is: manifest, API routes, menu
    contributions, content per namespace). No management module knows the platform; delivery
    modules use the `-api` modules, starters and apps wire the implementations
  - `platform/` — delivery only: the protocol, REST, the screens, security, the CLI, the starters
    and the apps; no tools, session, loop or shared module knows it. Spring lives in
    `platform/spring/` and nowhere else under `agents/` (held by `LevelDependencyTest` on the
    POMs and `AgentsArchitectureTest` on the bytecode; the list of exceptions there is empty,
    the demos are left out). Quarkus, Vert.x and CDI live in `platform/quarkus/` the same way,
    and neither folder declares a module of the other. Directly under `platform/` lie the
    framework-free modules both use: `mc-agent-host` (what a host does to the runtime and to a
    request whatever serves it: the runtime's builder, the namespace of a request, recording the
    signed-in user), the screens (`mc-agent-admin-ui-service`, `mc-agent-chat-ui-service`,
    `mc-agent-registry-admin-ui-service`), `mc-agent-protocol`, `mc-agent-protocol-openai`,
    `mc-agent-protocol-runtime`, `mc-agent-workflow-host` (the workflow admin of a host),
    `mc-agent-seeds` and `mc-agent-seeds-workflow` (the bundled initial data)
    and `mc-agent-command-app` (`mc`, the runtime
    as a shell command on `ManagementRuntimeBuilder`)
    - `quarkus/`, one flat folder per module, named after its Spring counterpart
      (`mc-agent-quarkus-session`, `-security`, `-namespace`, `-chat-ui`, `-admin-ui`,
      `-mcp-export`, `-admin-ui-app`): CDI producers and Vert.x routes only, every rule in the modules above.
      `mc-agent-quarkus-ui-endpoint` serves a `UiRouter` on Vert.x Web
    - `spring/`, one flat folder per module:
      - apps: `mc-agent-api-app` (agent server, streaming via SSE), `mc-agent-admin-ui-app`
        (admin UI, port 9090)
      - REST: `mc-agent-api-rest` (the REST API as a library), `mc-agent-api-responses-rest`
        (the OpenAI Responses API shape)
      - screens: `mc-agent-admin-ui-rest` (the admin UI as a library), `mc-agent-chat-ui-rest`
        (the chat), `mc-agent-registry-admin-ui-rest` (`/registry`),
        `mc-mcp-gateway-admin-ui-rest` (`/mcp-gateway`), `mc-mcp-export-admin-ui-rest`
        (`/mcp-exports`), each embedded by the admin app
      - `mc-agent-security`: the login and API-token security both apps share
      - the starters `mc-agent-starter-*` (above)
      - `mc-agent-cli`: terminal REPL client

## Architecture notes

### Agentic runtime

The agents area implements **meta-assistants**: an agent is *system prompt + model + tools*
with its own session, memory and message history. A main agent can call specialized
sub-agents via a tool (e.g. `run_agent("web-researcher", "…")`); each sub-agent runs in its
own session and can call sub-agents recursively. Turns and tool calls run as tasks on the
task queue. What becomes of a tool call is in the messages of its session and nowhere else:
whoever runs it tells a `ToolCallListener` what it asks (an `INTERRUPTION`, onto which the answer
is written; the first one counts) and what it ends with, and reads them back
(`TurnHistory.stateOf`). The bare loop keeps the same messages in its `TurnJournal`. Architecture diagrams live
in [`agents/doc/`](../../agents/doc/).

### Semantic UI (external)

A Spring Boot controller returns a typed `UiPage` tree of `UiNode`s; the same tree renders
as SSR HTML, as a live SPA, or inside the visual editor. The framework lives in
[mindconnect-ai/mc-semantic-ui](https://github.com/mindconnect-ai/mc-semantic-ui) with its
own docs site; the admin UIs here depend on `mc-semantic-ui-core` and the `ext-*` addons.

### Workflow engine

Workflows are trees of typed steps (`IfStep`, `ForEachStep`, `CallWorkflowStep`, `CodeStep`,
…) executed against a `WorkflowContext` with scoped variables and expression resolution
(built-in MiniScript, plus BeanShell, JavaScript (GraalJS), Groovy or Jython as addons).
Persisted workflows can be exposed as agent tools (`mc-agent-tools-workflow`).

### Docs site

`website/` is a Docusaurus site deployed via GitHub Pages from this repo
(`.github/workflows/docs.yml`). Keep it in sync with code changes.

## Patterns with a name

An agent that reinvents one of these did not look left and right. The name is
the thing to grep for.

- **Typed ids.** Every entity is addressed by `record XId(String value) implements EntityId`,
  never by a bare `UUID` or `String`; in JSON an id is its plain value — by its shape, one
  `String` and a static `of(String)`, which `ConventionJsonModule` of every `JsonMapperFactory`
  mapper reads and writes, so the record carries no Jackson. The record lives in
  the module that owns the entity; `mc-agent-domain` admits a type only when two modules
  that do not depend on each other need it. Template: `ConversationId`.
- **API/adapter seam per module family.** `mc-<x>-api` holds `domain` and `port`; `mc-<x>` the
  application `service` with its stores in memory; the adapters `mc-<x>-file` and `mc-<x>-pg` sit
  beside them in the same level directory, the Postgres one storing domain objects as JSONB through
  `common/mc-jdbc`.
- **Namespace at the adapter, not in the id.** Ids, domain objects, ports and services carry
  no namespace. A persistence adapter takes the `ScopeSupplier` in its constructor and asks
  it on every call for the namespace (`Scope` = namespace + optional `UserId` + host
  attributes); one adapter serves every namespace — an in-memory one keeps its entries in a
  `NamespaceMap` and reads the entry of `scope.namespace()`. The one supplier is a `ThreadBoundScopeSupplier`
  (`mc-agent-scope`), one per runtime: with a home scope for a library or a local installation
  (`ScopeSupplier.withHome`), strict for a server (`ScopeSupplier.strict()`), which binds per request and per queued task
  via `CallerBoundWorker` (`mc-agent-session-taskqueue`), which reads the namespace, user and attributes from the task's payload and runs the task through `ScopeSupplier.callIn`, and so knows no thread binding. Work a namespace needs once per process is a `NamespaceFirstUse`
  (`mc-agent-scope`) registered with `ThreadBoundScopeSupplier.onBind` (example: `NamespaceSeeding`);
  what a store does when a namespace is deleted is a `NamespacePurge` (`mc-namespace-api`). Decision: [0007](../decisions/0007-scope-supplier-per-call.md).
- **Builders.** A component is assembled with one builder per level, a class of its own in a
  module named `*-builder`: `LlmGatewayBuilder` (`llm/mc-llm-builder`), `AgentLoopBuilder`
  (`agents/loop/mc-agent-loop-builder`), `SessionRuntimeBuilder`
  (`agents/session/mc-agent-session-builder`), `ManagementRuntimeBuilder`
  (`agents/management/mc-agent-management-builder`, which the Spring starter builds its runtime
  with: the installation's plugin list and its order live there). `build()` returns the port, closes what it made,
  and takes the adapters with foreign jars as optional dependencies, failing at once with the
  missing artifact; the rules are in [conventions](conventions.md#assembling-a-component).
- **A runtime is a container; the API is what it hands out: handles and services.** `SessionRuntime`
  hands out a `SessionHandle` on one session (`openSession`, `openExistingSession`) and, for whoever works by
  id, `sessionService()` and `turnService()`, and closes them. `ManagementRuntime` stands alone, it is
  no `SessionRuntime`: it is the one interface for every client — the management's services and
  `openSession`/`openExistingSession` with a `ManagedSessionHandle`, each acting for the caller the
  runtime knows (in the process the scope bound on the calling thread) and checking access itself,
  beside what is installation-wide (`userService()`, `userToolService()`, `namespaceService()`).
  `LocalManagementRuntime` adds `scopeSupplier()` and `in(scope)`, the runtime acting for one scope
  on any thread. A handle holds the runtime and the session id, knows no scope and checks nothing of
  its own. Whoever holds a
  session is given its handle, whoever works with sessions or turns by id the service, not the
  runtime. The rule for users: `website/docs/agents/architecture.md`.
- **`*Service` and `*Management`.** A `*Service` is the in-port of one area at its own level, over that
  area's own records, stateless, every call naming its id: `SessionService` and `TurnService` over `Session`
  and `TurnMessage`, `UserService`, `LlmConfigService`, `NamespaceService`. A `*Management`
  (`mc-agent-management-api`: `SessionManagement`, `SessionWorkspaceManagement`, `AgentManagement`,
  `AccessManagement`) is a port of the management level, which a `ManagementRuntime` hands out: it works on
  the `Managed*` records — `ManagedSession`, `ManagedAgent`, `ManagedMessage`, which carry what the management
  keeps beside the area's own record (title, owner, stored agent, status, version) — and does what only the
  management does (rename, delete, fork, switch to a stored agent, grant). A new port is a `*Service` unless it
  answers `Managed*` records or acts for the management level; then it is a `*Management`.
- **Plugins.** A session runtime is plugins in one `PluginRegistry`: the ports and hook points
  in `mc-agent-session-api`, the core plugins in `mc-agent-session`, the ones a runtime can leave
  out in `mc-agent-plugins-standard`, and one module per dependency a plugin brings
  (`mc-agent-plugin-llm`, `-filestore`, `-jtokkit`, `-toolregistry`). The session builder installs
  them; the Spring starter (`mc-agent-starter-session`) builds the runtime with it and exports
  its beans. A tool call has two hook points: `ToolHook.CALL` (`mc-agent-tool-api`) for every call,
  whoever makes it, and inside it `SessionHook.TOOL_CALL` for what needs the session or the turn
  (decision [0012](../decisions/0012-tool-hook-for-every-tool-call.md)).
- **Installers live with the entity.** A registry installer is contributed by the module
  that owns the entity (the workflow one is `mc-agent-registry-workflow`, so the registry does not
  bring the engine).
- **Provider seams.** A kind of external account plugs in through a `ServiceLoader`
  provider, not through a new tool: `MailProvider` (IMAP is one), `CalendarProvider`
  (CalDAV is one), `MailListViewFactory` for a new kind of mail list. Tools name an account
  `provider.key` or `all`; every state-changing action is a tool of its own so a binding
  can require approval.
- **Persistence picks.** `mindconnect.persistence.kind` (`file`, the default, `postgres` or `memory`) says
  where the stores keep their data; `mc-agent-starter-file` and `mc-agent-starter-postgres` only bring
  the stores, with users and tokens, onto the class path, where each chooses itself.
- **One `ObjectMapper` per runtime**, injected; a class does not build its own.
- **Definition : Instance** names the configured thing and the running thing
  (`AgentDefinition`, `SkillDefinition` for what is configured; `WorkflowInstance`, `StepInstance` for what runs).

## Key technologies

- **Java 21** (virtual threads, modern language features)
- **Spring Boot 3.5.x** for the deployable apps (Spring Web, Security; streaming via SSE) —
  the core libraries are framework-free
- **Lombok** for boilerplate reduction
- **Jackson** for JSON/YAML and polymorphic UiNode (de)serialization
- **Multi-language scripting**: MiniScript (built-in), BeanShell, JavaScript (GraalJS), Groovy, Jython (workflows)
- **Postgres** (pgvector vector-store backend, task-queue JDBC store); file-based persistence by default
- **MCP** (Model Context Protocol) support via `mc-mcp-proxy`
