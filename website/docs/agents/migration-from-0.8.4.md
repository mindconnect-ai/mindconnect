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
   ([below](#tools-that-change-things-ask-first)), and rename the
   [renamed tools and parameters](#renamed-tools-and-parameters) where you name them yourself.
6. On a server, check [who may do what](#who-may-do-what)
   and the [new defaults](#new-defaults-on-a-server): CORS and MCP servers on the host are off unless set.
7. Rename the [setting keys](#renamed-setting-keys) (the old ones still work
   in @mc.version@ and log a warning).
8. Update REST and SSE clients for the [changed shapes](#rest-and-sse).
9. Start once, read the log for the migration lines and warnings.

## What a minor release may change

Two promises hold from 0.9.0 on, so code written against it keeps compiling and running; the rule for
every type of the Java API — enums, sealed types such as `ToolOutput`, records — is on
[Architecture](./architecture.md#values-and-builders):

- **Event families and enums grow.** The sealed event families (`TurnStreamEvent`, `SessionStreamEvent`,
  `SessionLifecycleEvent`, `ResponseEvent`, `ConversationItem`, `LlmChatStreamChunk`, `ContentPart`) and the
  enums a caller switches over (`SessionStatus`, `TurnStatus`, `PermissionMode`) may get a new member in a
  minor release. A `switch` over one in your code needs a `default` branch.
- **Records are built with `of` and changed with `with…`.** A record's canonical constructor and its
  components in a deconstruction pattern (`case TurnEvent(var kind, var id, ...)`) are not stable API: a minor
  release may add a component. Build a record with its `of` factory, change it with its `with…` methods,
  and read it through its accessors.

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
| `ToolFactory`, `MultiToolProvider` | `ai.mindconnect.agent.tool` | one interface, `ToolProvider` in `ai.mindconnect.agent.tool.port.out` |
| `ToolRegistry` | `ai.mindconnect.agent.tool`; `resolve(agentTool, scope)`, `resolveAll`, `knownToolNames()`, `subgroupOf(name)`, `connectionSpecOf(name)`, `connectionTesterOf(provider)` | `ai.mindconnect.agent.tool.port.out`, in the form of `ToolProvider`: `resolve(ToolRequest)` (`ToolRequest.of(binding)`, `withCaller(scope)`), no `resolveAll`, `toolNames()`, `subgroup(name)` (an `Optional<String>`), `overridesSchema(name)` (an `Optional<Schema>`), `connectionSpec(name)`, `connectionTester(provider)`; the workflow `ToolInvoker.knownToolNames()` is `toolNames()` too |
| `ToolEnvironment` | `ai.mindconnect.agent.tool`; `get`, `getString` (`Optional`), `require`, `requireString` (throw) | `ai.mindconnect.agent.tool.port.out`; `find`, `findString` (`Optional`), `get`, `getString` (throw) |
| `ToolAdvisor` | `ai.mindconnect.agent.tool` | gone: a `before`, `after` or `around` hook on `SessionHook.TOOL_CALL` ([hooks](./guards-and-hooks.md)) |
| `AgentTool` | `ai.mindconnect.agent.tool` | `ToolBinding` in `ai.mindconnect.agent.loop.domain` |
| `ToolCallScope` | `ai.mindconnect.agent.tool` | `ai.mindconnect.agent.tool.domain`; `Optional` for what may be absent, `Path` for the directories, one `SessionDirectories` (`directories()`) |
| `VectorStores`, `VectorStore` | `ai.mindconnect.vectorstore.tools` | `VectorStoreService` (`get`, `getOrCreate(name, VectorStoreSpec)`) and the handle `VectorStore` in `ai.mindconnect.vectorstore.port.in` (`mc-vector-store-api`), from `runtime.get(VectorStoreService.class)` |
| `UserToolService` | `ai.mindconnect.user.service` (a class; `of(UserId)`) | an interface in `ai.mindconnect.user.port.in` (`mc-user-api`): `getUserTools(UserId)`, `findUserTool(UserId, UserToolId)`, `create(user, NewUserTool.of(name)…)`, `update(user, id, UserToolChange.of(tool)…)`; from `ManagementRuntime.userToolService()`, the scope user's own from `in(scope).ownToolService()`; `update`, `updateMembers` and `setEnabled` answer the `UserTool` (were `Optional`), `remove` is `delete` and answers nothing (was `boolean`), and an id that is not the user's throws `NotFoundException` |
| `PreferenceService` | `ai.mindconnect.user.service` (a class) | an interface in `ai.mindconnect.user.port.in` (`mc-user-api`); the class is `ai.mindconnect.user.service.DefaultPreferenceService`: `new PreferenceService(repo)` → `new DefaultPreferenceService(repo)` |
| `Namespace`, `ScopeSupplier` | `ai.mindconnect.agent` | `ai.mindconnect.agent.scope` |
| `SessionId`, `UserId`, `AgentId` | `ai.mindconnect.agent` | unchanged |
| `FileStore`, `FileStoreBackend` | `ai.mindconnect.filestore` | `ai.mindconnect.filestore.port.out` |
| `McpGateway` | `ai.mindconnect.mcp.gateway` | `ai.mindconnect.mcp.gateway.port.in` |
| `OAuthProviderContribution` | `ai.mindconnect.credentials.oauth` (`mc-credentials`) | `ai.mindconnect.credentials.port.out` (`mc-credentials-api`) |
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
| `ParamFormFields` | `ai.mindconnect.workflow.admin.ui` (`mc-workflow-admin-rest`) | `ai.mindconnect.workflow.step.form` (`mc-workflow-step-form`) |
| `WorkflowRunService` | `ai.mindconnect.workflow.admin.run` (`mc-workflow-admin-rest`); `run(workflow, params)`, `run(workflow, params, listener[, persist])` | a host takes the interface `WorkflowRunner` (`ai.mindconnect.workflow.run`, `mc-workflow`) from the runtime, `runtime.get(WorkflowRunner.class)`, instead of making the class (now in `mc-workflow-persistence`): `run(WorkflowRunRequest.of(id, workflow).withParams(params).withStartedBy(user))`, with `withListener(…)` and `withPersist(…)`; the report types are `WorkflowRunner.RunReport`, `.Outcome`, `.RunEntry`, … |
| `WorkflowEventListener` | `beforeStepExecute`, `afterStepExecute`, `onStepExecuteError` | `onStepStarting`, `onStepFinished`, `onStepFailed` |
| `PostgresPersistenceConfig`, `ResponsesApiConfiguration` | `ai.mindconnect.agent.starter.postgres`, `ai.mindconnect.agent.responses.config` | `PostgresPersistenceAutoConfiguration`, `ResponsesApiAutoConfiguration`, same packages: update an `afterName` or `excludeName` that names one |
| `DomainException.notFound(entity, id)` | `ai.mindconnect.common` | `NotFoundException.of(entity, id)` in `ai.mindconnect.common`, a `DomainException` with the code `NOT_FOUND` |

`ToolFactory` and `MultiToolProvider` are one interface, `ToolProvider`: it names its tools in
`toolNames()` (was `name()` of a factory) and builds one with `Optional<Tool> create(ToolRequest)`,
where `request.toolName()`, `request.binding()` and `request.caller()` (an
`Optional<ToolCallScope>`) replace the `AgentTool` and `ToolCallScope` parameters; a provider of one
tool returns `Optional.of(tool)`. `subgroup(toolName)` answers an `Optional<String>`,
`overridesSchema(toolName)` an `Optional<Schema>` (`mc-schema`), and `ToolFactory.of(tool)` is
`ToolProvider.of(tool)`; `ToolFactorySource` is `ToolProviderSource` (`providers()`) in
`mc-agent-tool-api`. What the factory read of the `AgentTool` it reads of the binding (`overrides()`, `description()` as
`Optional`, `needsApproval()`, `maxResultChars()` as `OptionalInt`). An
extension jar with tools is rebuilt against `mc-agent-tool-api`.

The lookups of `ToolEnvironment` follow the verb rule, and two names changed
their meaning: `get(Class)` and `getString(key)` now throw where the value is
missing, and the `Optional` ones are `find(Class)` and `findString(key)`.
Rename `get` → `find` and `getString` → `findString` first, then `require` →
`get` and `requireString` → `getString`. An own `ToolEnvironment` implements
`find` and `findString`.

An unknown id is one exception, `ai.mindconnect.common.NotFoundException` (REST: `404 not_found`):
an unknown session or turn throws it where 0.8.4 threw `IllegalArgumentException`
(`SessionManagement.getSession` and the other session calls, `SessionService`, `TurnService`), a
namespace that does not exist (`NamespaceService`) too, and
`AgentManagement.delete` of an unknown agent throws it as well. So do the calls that are new: a handle
whose session or turn is gone, `openSession(agentId)` and `useAgent` for an unknown agent, and
`VectorStoreService.get` for a store the caller may not read (a name no store is registered under
still answers the default template's store; `findDefinition(name)` tells a typo from an empty store). It is also
thrown for an unknown file, attachment, memory entry, waiting message, vector-store template, index or
entry, LLM config and MCP server; `BoundConnections.get` keeps `NoSuchElementException`. `PluginRegistry.get` and
`ToolEnvironment.get` throw `IllegalStateException`: a missing service is a wiring error.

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
| `ai.mindconnect.agent.tool.ToolFactory` | `ai.mindconnect.agent.tool.port.out.ToolProvider` |
| `ai.mindconnect.agent.tool.MultiToolProvider` | `ai.mindconnect.agent.tool.port.out.ToolProvider` |
| `ai.mindconnect.filestore.FileStoreBackend` | `ai.mindconnect.filestore.port.out.FileStoreBackend` |
| `ai.mindconnect.mail.MailProvider` | `ai.mindconnect.mail.port.out.MailProvider` |
| `ai.mindconnect.calendar.CalendarProvider` | `ai.mindconnect.calendar.port.out.CalendarProvider` |
| `ai.mindconnect.credentials.oauth.OAuthProviderContribution` | `ai.mindconnect.credentials.port.out.OAuthProviderContribution` |
| `ai.mindconnect.vectorstore.VectorStoreBackend` | gone: a vector store keeps its chunks in an index (Admin UI, *Indexes* tab) |
| `com.fasterxml.jackson.databind.Module` (read by the runtime) | no longer read: a plugin calls `registry.contribute(Module.class, …)` |

The workflow SPIs (`WorkflowConfigurer`, `DslStepBuilder`, `AdminStepPlugin`)
are unchanged. New: `ai.mindconnect.agent.tool.port.out.DocumentTextReader`, and
`ai.mindconnect.workflow.domain.StepData` for an own workflow step type: list its
data class there, and override `getType()` with a fixed id, so a stored workflow
names the step by that id instead of by its class name (see
[Custom steps](../workflow/custom-steps.md#as-json)).

In a Spring Boot application an extension's `Plugin` may also be a bean. The
starter no longer makes the runtime's mapper the application's `ObjectMapper`:
the application keeps Spring Boot's (or its own bean), and a bean that wants
the runtime's mapper, with the ids and messages of the runtime as its modules
write them, asks for it with
`@Qualifier(SessionAutoConfiguration.OBJECT_MAPPER)`; a `JsonMapperCustomizer`
bean (`mc-jackson-plugin`) still changes the runtime's mapper.

The runtime's services are no Spring beans. The starter's beans are
`LocalManagementRuntime` (also injected as `ManagementRuntime`),
`ThreadBoundScopeSupplier` and `PluginRegistry`, beside `JsonMapperFactory`, the
runtime's `ObjectMapper` under the qualifier `mindconnectObjectMapper` only, and,
under Postgres, the data source `mindconnectDataSource`.
Inject the runtime and call its getter or `runtime.get(X.class)` /
`runtime.find(X.class)`. The other way round, a service of your own reaches the
runtime through a `Plugin` bean that provides it, or through a
`SpringServiceBeanPlugin(name, context, types...)` bean that lists the bean
types; a bean of the service's type alone is not picked up, and a tool's
`ToolEnvironment` does not find it
(see [Spring Boot](./spring-starter.md) and [Plugins](./plugins.md)).

## Tools that change things ask first

A tool that changes something outside the conversation says so
(`Tool.needsApproval()`), and where no permission rule covers it, the turn
stops for an approval. Asking by default: `bash`, `file_write`, `file_edit`,
`document_write`, `process_kill`, `code_execute` (local and remote), the mail
tools that send, move, delete or mark read, `mail_attachment_fetch`, the calendar tools that create,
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

## Renamed tools and parameters

| 0.8.4 | @mc.version@ |
|---|---|
| `read_document` | `document_read`; needs only `path`, and reads from the first page on without a range |
| `read_document_section` | `document_section_read` |
| `grep_document` | `document_grep`; `context_lines` → `context`, `case_sensitive` → `ignore_case` (the opposite; default `true`) |
| `web_read`, `web_read_browser`: `createLinkList` | `create_link_list` |
| `web_search`: `max_results` | `limit` |
| `vector_search`: `top_k` | `limit` |

`mail_read` requires `id`.

Stored data is renamed for you ([data migrations](#data-migrations), `tools-and-parameters-renamed`):
the bindings and instructions of stored agents and of the agent copy each session keeps, a session's
approved and activated tools, stored skills, workflows, the operator's tool settings, users' own
tools and grants. A session's earlier messages keep the old names, and the tools still accept the
former parameter names.

Rename by hand what no migration reaches: `mindconnect.tools.disabled`, agent and skill files on
disk, permission rules in a `settings.json` or in code, and your own code.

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
  As in 0.8.4, a thread started while a scope is bound inherits it, and a
  thread created elsewhere — a pool's thread that exists already — does not:
  hand it work with `ThreadBoundScopeSupplier.wrap(…)`, or bind there with
  `runIn(scope, …)`
  ([what crosses threads](./scope.md#running-code-in-another-scope)).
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
| A browser page on another origin calling the REST API (`mindconnect.cors.allowed-origins`) | refused: the default is empty, pages of the server's own origin only (0.8.4: `*`); `GET /api/version` still answers every origin | list the origins, `MINDCONNECT_CORS_ALLOWED_ORIGINS=https://a.example,https://b.example`, or `*` |
| MCP servers registered as a local process or a container (`mindconnect.mcp.allow-process`, `mindconnect.mcp.allow-docker`) | do not start: both default to `false`, with sign-in or without (0.8.4: on while sign-in was off) | `MINDCONNECT_MCP_ALLOW_PROCESS=true`, `MINDCONNECT_MCP_ALLOW_DOCKER=true` |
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

Five rules changed for every endpoint under `/api` of the [REST API](./rest-api.md#conventions)
(the first three for `/api/workflows` and `/api/workflow-instances` too; none for `/v1`):

| | 0.8.4 | @mc.version@ |
|---|---|---|
| A list | a bare array `[…]` | `{"data": […], "hasMore": false}` |
| An enum value, written and read | upper case (`ACTIVE`, `SPEECH_TO_TEXT`) | lower case with underscores (`active`, `speech_to_text`), read in that spelling alone: any other is a 400 `invalid` that names the values there are |
| A refused request | `{"error": …}`, plain text, an empty body, Spring Boot's error body, `{error, maxFileSize, maxRequestSize}` for a 413, `{status, error, message}` for a 401 or 403 of the sign-in | one body, `{error, code}`, with the codes `invalid`, `unauthorized`, `forbidden`, `not_found`, `turn_not_running`, `stale_version`, `name_taken`, `read_only`, `unfinished_turn`, `wrong_kind`, `too_large`, `not_configured`, `failed` ([REST API](./rest-api.md#refusals)) |
| A field of a stream frame that is not set | sent as `null` | left out |
| A key a request body does not have | ignored (a `userId` in `POST /api/sessions`) | a 400 `invalid` that names the key |

Stored data keeps its form and needs no migration: session files and stores still hold the enum
names in upper case, only HTTP bodies and stream frames are spelled anew.

What was renamed or removed:

| 0.8.4 | @mc.version@ |
|---|---|
| `GET /api/sessions/{id}/history` | `GET /api/sessions/{id}/messages` |
| `POST /api/sessions/{id}/chat` with a text body of any content type | JSON alone, `{message, parts?}`; another content type is a 415 `invalid` |
| `POST /api/llm-configs` creates, or replaces the config of the `id` in the body | `POST /api/llm-configs` always creates and answers the stored config; `PATCH /api/llm-configs/{id}` changes one by merge patch |
| `GET /api/sessions/{id}/stream?afterSeq=` | `?lastSequence=` |
| `GET /api/transcriptions/{id}/events?afterSeq=`, announced as `eventsUrl`; `channelId` in the job | `GET /api/transcriptions/{id}/stream?lastSequence=`, announced as `streamUrl`; no `channelId`; a job waiting on other tasks is `queued`, never `suspended` |
| transcription frame flat, `{status, text?, language?, error?}`, its kind also the SSE `event:` name | `{sequence, event: {type, text?, language?, error?, code?}}`: the kind is `event.type`, no SSE `event:` name; a `failed` one carries `code: "failed"` |
| transcription job: `durationSeconds`, `submittedAt` | `durationMillis`, `createdAt`; a failed job carries `code: "failed"` beside `error` |
| `DELETE /api/sessions/{id}/chat` cancels the turn | `POST /api/sessions/{id}/cancel` |
| `GET /api/sessions/{id}/memory` | `GET /api/sessions/{id}/working-memory` |
| `GET`, `POST /api/sessions/{id}/files`; `DELETE …/files?file=` with an id or a name | `GET`, `POST /api/sessions/{id}/attachments`; `DELETE …/attachments/{name}`, by name alone |
| `POST /api/vector-stores/templates` creates or replaces a template | `PUT /api/vector-stores/templates/{name}`; an index likewise, `PUT /api/vector-stores/indexes/{name}` |
| `DELETE /api/sessions/{id}/messages?fromSeq=&toSeq=` | `?fromSequence=&toSequence=` |
| session stream frame `{seq, turnId, run, event}`; chat stream frame bare, `{type, …}` | both streams `{sequence, turnId, event}`; `run` is gone |
| `attached` frame bare, with `firstBufferedSeq`, `latestSeq`, `liveRun`; `incomplete` frame bare, with `turnId` | wrapped too: `{event: {type: "attached", firstBufferedSequence, latestSequence, liveTurnId, interruptions}}` and `{turnId, event: {type: "incomplete", interruptions}}`, both without `sequence`; `liveRun` is gone |
| `error` frame with the message in `text`; `sub_agent_started` with `depth` | `{type: "error", error, code: "failed"}`; no `depth` |
| `tool_call_result`, `tool_call_failed`: `durationMs` | `durationMillis`, left out where nobody measured it |
| `sub_agent_event` with the sub-agent's frame in `inner` | in `event` |
| `sub_agent_done` with `finalText`; `sub_agent_error` for a failed sub-agent | `sub_agent_done` for every sub-agent that is over, with `status` (`completed`, `incomplete`, `cancelled`, `failed`), its answer in `text` and, when it failed, `error` |
| attaching a file: 200 with `status: "failed"` and `error` when it failed; 400 for an unknown `fileId` | 500 `failed`; 404 `not_found`; an attached file answers `{file, store, message}`, without `status` |
| a chat part's `kind` in any case, `document` for `file`; 400 for an unknown `fileId` | `image` or `file` as written, any other is a 400 `invalid`; an unknown `fileId` is a 404 `not_found` |
| `POST /api/vector-stores/stores/{name}/search`: `topK` | `limit` |
| a file's `contentType`, `size`, `creator` (`/api/files`) | `mediaType`, `sizeBytes`, `userId`, wherever the API answers a file: `id` or `fileId`, `name`, `mediaType`, `sizeBytes`, `createdAt`, `userId` |
| `GET /api/llm-configs/providers`: `name` | `provider` |
| `POST /api/llm-configs/{id}/test`: `errorMessage`, `durationMs`; `finishReason` `STOP`, `""` without one | `error`, `durationMillis`; `finishReason` `stop`, `tool_calls`, `length`, left out without one |
| `/api/workflows`, `/api/workflow-instances`: a run's `outcome` `SUCCESS`, `HALTED`, `ERROR`; a stored run's `status` `HALTED`, `FINISHED`, `ERROR`; a streamed step's `state` `RUNNING`, `FINISHED`, `ERROR` | `success`, `halted`, `error`; `halted`, `finished`, `error`; `running`, `finished`, `error` |
| `POST /api/workflows/{id}/run/stream`: SSE events named `step` and `result`, each with a flat body (`{step, type, state, error?}`, the run result) | no `event:` name; `{event: {type: "step", step, stepType, state, error?}}` and a last `{event: {type: "result", outcome, instanceId, result, error}}` |
| `/api/workflows`, `/api/workflow-instances`: a refusal without a body; resuming a run that is not halted, or whose workflow is gone, 409 | `{error, code}`; 400 `invalid` for a run that is not halted, 404 `not_found` when its workflow is gone |
| `/v1/responses`: `incomplete_details.reason` `max_tool_calls` for the agent's round cap | `max_rounds` |
| `/v1/responses`: an unknown `conversation` or `previous_response_id` starts a new session | 404 `invalid_request_error` with `param` naming it, also for one that is not the caller's |
| `/v1`: a 404 with the error `type` `not_found` | `invalid_request_error`; what the caller may see but not do is a 403 `permission_error` |
| `/v1/files/{id}`: `created_at` the time of the request | when the file was stored |

New: `PATCH /api/sessions/{id}` (`{title?, agentId?}`), `POST /api/sessions/{id}/fork` and
`…/fork-as-child`, `POST /api/sessions/{id}/steer`, `GET /api/sessions/{id}/waiting-messages`,
`GET /api/access/members` and `PUT /api/access/members/{email}`
([REST API](./rest-api.md)). In detail:

- `/api/agents` and `/api/skills` speak the runtime's shapes, `ManagedAgent` (`{id, version,
  status, createdAt, updatedAt, group, icon, welcomeMessage, definition: {name, description,
  instructions, modelSettings, tools, maxRounds, metadata}}`) and `Skill`: `POST` takes them
  whole, `PATCH` takes a JSON Merge Patch of them (see
  [REST API](./rest-api.md#changing-by-merge-patch)); `PUT /api/agents/{id}`,
  `PUT /api/agents/{id}/tools` and `PUT /api/skills/{id}` are gone. Read `agentId` for
  `agentDefinitionId`.
- `GET /api/version` is new and answered without sign-in: `{"version": "…", "api": 2}`.
  `api` rises only when the REST or SSE API breaks; a server without the endpoint
  (0.8.4 and earlier) speaks `1`. A client asks it first, and a client written for
  0.8.4 has to be updated ([REST API](./rest-api.md#version)). The published
  clients (`mc-clients`: launcher, chat, VS Code extension) up to 1.5.0 speak `1`;
  a @mc.version@ server needs their next release, which speaks `2`.
- `GET /api/sessions` answers with `{id, userId, parentId, agentId, title,
  type, status, workingDirectory, additionalDirectories, createdAt, turnId,
  turnStatus, agentOutdated, agentChangedInSession}`;
  `status` is `idle`, `busy`, `needs_approval` or `needs_input`.
- `PUT /api/sessions/{id}/working-dir` is `PUT /api/sessions/{id}/directories`, with
  `workingDirectory` and `additionalDirectories` in the body (they were `workingDir`
  and `additionalDirs`).
- A vector store answers `template` and `userId` (were `templateName`, `owner`); search hits
  name their entry `id`, `type`, `source`, `container`, as the selector of a search does (were
  `entityId`, `entityType`).
- `POST /api/vector-stores/stores/{name}/chunks` is gone: write a text with
  `PUT /api/vector-stores/stores/{name}/documents/{id}`.
- `GET /api/sessions/{id}/messages` (was `…/history`) answers with the session's messages:
  `sequence`, `sentAt` and `message` (`type` `user`, `assistant`, `tool_call`,
  `tool_dispatched`, `tool_result`, `interruption` — what a call asked, with its
  answer; content parts with `kind`). It was
  `sequenceNum`, `senderType` and `content` as text.
- `GET /api/users/{id}/stream` sends `session_started`, `session_titled`,
  `session_status` and `session_deleted`, each in the frame of every stream,
  `{event: {type, sessionId, …}}` (was flat), after a first `{event: {type: "attached"}}`;
  `turn_started`, `turn_finished`,
  `approval_requested`, `approval_answered`, `seq` and `afterSeq` are gone. A
  client that was away reads the session list anew.
- The chat stream ends a cancelled turn with `done`, whose `status`
  is `cancelled`, instead of `error`; every `done` frame carries how the turn ended as `status`
  (`completed`, `incomplete`, `cancelled`), for an incomplete one why as `incompleteReason`
  (`max_output_tokens`, `max_rounds`), and the turn's answer as `text`. `GET /api/sessions/{id}/stream` closes a cancelled turn
  with that `done` frame and a failed one with an `error` frame, so a second
  client attached to the session learns that the turn is over. New frames: `steered` (`text`, `messageId`), and for what a tool call asks — an approval, a
  question of `ask_user` — `interruption_requested` and `interruption_resolved` (`status` `approved`,
  `rejected`, `timed_out`, `answered`) in place of the approval frames. `GET /api/sessions/{id}/interruptions`
  lists the open questions of the whole session tree and `POST …/interruptions/{interruptionId}/answer`
  answers one, in place of `…/approvals` ([REST API](./rest-api.md#interruptions)).
- An approval is answered with a JSON body, no longer with `?approved=&scope=`:
  `{"approved": true}`, with `"remember": "session"` for the rest of the session (was
  `scope=session`), `{"approved": false, "text": "…"}` to reject, `{"text": "…"}`
  for a question. The answer is `{turns, notDelivered}`: 200 when delivered, 404
  when nothing waits under that id. `POST …/approvals/{callId}/continue` is gone
  and the answer has no stream: the turn goes on on `GET /api/sessions/{id}/stream`.
  The `incomplete` frame lists `interruptions` (was `pendingApprovals`); each carries its `id`,
  which the answer names, and the `call` that waits with its `arguments`.
- `tool_call_started`, `tool_call_result` and `tool_call_failed` carry the call's
  `callId`. The frames
  `reviewing`, `reviewer_decision`, `response_revised` and `sub_agent_error` are no
  longer sent, and the fields `reviewerName`, `verdict`, `reason`, `finalText` and `blocked` are gone
  ([the frames](./rest-api.md#chat)).
- A stale version answers 409 with `{error, code: "stale_version", expectedVersion,
  storedVersion}`; every other refusal has `error` and `code` alone.
- `DELETE /api/sessions/{id}/messages` answers 409 (`unfinished_turn`) for messages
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
| `tools-and-parameters-renamed` | the [renamed tools and parameters](#renamed-tools-and-parameters) under their new names in stored agents, the agent copies and tool lists sessions keep, stored skills, workflows and the operator's tool settings; messages already in a session's history keep the old names |
| `tools-and-parameters-renamed-installation` | the same in the tools users keep in their own account and in a namespace's grants on one tool; a grant on a pattern is left as written |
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
