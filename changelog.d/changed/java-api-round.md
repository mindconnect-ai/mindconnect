- **agents:** **Java API before 0.9.0, old → new:**
  - listeners say `on…` on every level: `TurnListener.event`/`delta`/`waiting`/`ended`/`listening` →
    `onEvent`/`onDelta`/`onWaiting`/`onEnded`/`onListening`; `SessionLifecycleListener.session` →
    `onEvent`; `ToolCallListener.asked`/`ended` → `onAsked`/`onEnded`;
    `AccessAuditListener.decided`/`changed` → `onDecided`/`onChanged`.
  - one tool SPI: `ToolFactory` and `MultiToolProvider` → `ToolProvider`
    (`META-INF/services/ai.mindconnect.agent.tool.port.out.ToolProvider`): `name()` → `toolNames()`,
    `create(ToolBinding, Optional<ToolCallScope>)` / `create(String, ToolBinding, Optional<ToolCallScope>)` →
    `Optional<Tool> create(ToolRequest)`; `subgroup(name)` answers `Optional<String>`, `overridesSchema()` →
    `overridesSchema(toolName)` answering `Optional<Schema>`; `ToolFactory.of(tool)` → `ToolProvider.of(tool)`;
    `ToolFactorySource.factories()` (`mc-agent-plugin-toolregistry`) → `ToolProviderSource.providers()`
    (`mc-agent-tool-api`). A provider whose bind throws is tried again; one that binds unavailable is not.
  - one `ai.mindconnect.common.NotFoundException` (a `DomainException`, code `NOT_FOUND`, REST `404 not_found`)
    for an unknown id: `DomainException.notFound(entity, id)` → `NotFoundException.of(entity, id)`; thrown instead
    of `IllegalArgumentException` for an unknown session or turn (`SessionManagement.getSession` and the other
    session calls, `SessionService`, `TurnService`, the handles); `AgentManagement.delete` of an unknown agent
    throws it too; `OwnToolService.update`/`updateMembers`/`setEnabled` answer `UserTool` and `delete` is `void`,
    each throwing it for an unknown id. `PluginRegistry.get`/`ToolEnvironment.get` stay `IllegalStateException`.
  - requests as records: `ModelGateway.ask(turnId, sessionId, prompt, listener, cancelRequested)` →
    `ask(ModelRequest)` (`ModelRequest.of(turnId, sessionId, prompt)`, `withListener`, `withCancelRequested`,
    `withPrompt`); `LlmEmbeddingModel.embed(endpoint, model, texts)` → `embed(endpoint, LlmEmbeddingModelRequest)`,
    as transcription and speech.
  - `SessionHook.TURN_AGENT` is told a `TurnAgentContext` (session id, user, parent, the session's agent;
    `TurnAgentContext.of(session)`) instead of the whole `Session`.
  - the Spring starter no longer makes the runtime's mapper the application's `ObjectMapper`: the application
    keeps Spring Boot's (as `spring.jackson.*` says) or its own bean; the runtime's is the bean
    `mindconnectObjectMapper` (`SessionAutoConfiguration.OBJECT_MAPPER`, not a default candidate), which the
    REST API, its streams and the voice socket write with. A bean that wants the runtime's mapper asks with
    `@Qualifier(SessionAutoConfiguration.OBJECT_MAPPER)`.
  - `LlmModelBundle` has one shape for every kind, by provider id: `chatModel()` → `chatModels()`,
    `embedding()`/`transcription()`/`speech()` and `transcriptionModelByProvider()`/`speechModelByProvider()` →
    `embeddingModels()`/`transcriptionModels()`/`speechModels()`; the standard bundle keys its OpenAI-compatible
    models under each of our providers. `LlmGatewayBuilder.embedding/transcription/speech(model)` →
    `embeddingModel/transcriptionModel/speechModel(provider, model)`; the gateways take the map alone.
    `LlmModelProvider.providerId()` is gone: `new LlmModelProviderId(provider.id())`.
  - sessions: `SessionWorkspaceManagement.getOwnDirectory` and `ManagedSessionHandle.getOwnDirectory` →
    `findOwnDirectory`; `ManagedSessionHandle.useAgent(String agentName)` → `useAgent(AgentId)` (find one by name
    with `AgentManagement.findAgentByName`); `SessionService.getUsage(id, false)` → `getUsage(id)`,
    `getUsage(id, true)` → `getUsageWithChildSessions(id)`; `SessionHandle.withdrawAllMessages()` is new, as
    `TurnService.withdrawAllMessages`.
  - Spring starter: `@Conditional(UserStoreCondition.class)` → `@ConditionalOnUserStore`;
    `UserStoreCondition.present(environment, classLoader)` → `PropertySetting.hasUserStore(environment, classLoader)`;
    the condition class itself is no longer public.
  - `ai.mindconnect.workflow.admin.ui.ParamFormFields` (`mc-workflow-step-form`) →
    `ai.mindconnect.workflow.step.form.ParamFormFields`, the package of its module.
  - stated in the Javadoc and on the upgrade page: the sealed event families and the switched-over enums may
    grow in a minor release (write a `default` branch); record constructors and deconstruction patterns are not
    stable API (use `of` and `with…`).
  - `TranscriptionService.listen(id, afterSeq, Consumer<TranscriptionEvent>)` → `listen(id, afterSeq,
    ObjLongConsumer<TranscriptionEvent>)`: each event comes with its sequence number.
  - `TurnMessage.interruption(callId, toolName, kind, details)` → `interruption(ToolCall call, kind, details)`; the
    message keeps the call's arguments (unless the details hold them already) and `interruptionCall()` reads the call.
- **agents:** `ManagedMessage` loses `tokens`, which no store filled.
- **agents:** not found is `NotFoundException` throughout: a gone session or turn behind a handle, an unknown
  agent for `openSession`/`useAgent`, `deleteMessagesFrom`, a missing namespace, `VectorStoreService.get` and the
  access wrappers that hide what one may not read (were `IllegalArgumentException`, `IllegalStateException`,
  `NoSuchElementException`).
- **agents:** `ManagementRuntime.openSession(String agentName)` → `openSession(AgentId)`, as `useAgent`; a name is
  found with `agentManagement().findAgentByName(name)`.
- **agents:** `VectorStoreService` lists named like the other services: `findDefinitions`, `findTemplates`,
  `findIndexes`, `findStoresListing` → `getDefinitions`, `getTemplates`, `getIndexes`, `getStoresListing`.
- **agents:** auto-configurations named `…AutoConfiguration`: `PostgresPersistenceConfig` →
  `PostgresPersistenceAutoConfiguration`, `ResponsesApiConfiguration` → `ResponsesApiAutoConfiguration`
  (update `afterName`/`excludeName` strings).
- **agents:** callbacks named `on…`: `AccessGrantFollower.renamed/deleted/changed` → `onRenamed/onDeleted/onChanged`,
  `SessionCleanup.deleting/deleted` → `onDeleting/onDeleted`, `WorkflowEventListener.beforeStepExecute/
  afterStepExecute/onStepExecuteError` → `onStepStarting/onStepFinished/onStepFailed`.
- **agents:** the tool provider base classes named like `ToolProvider`: `ServiceToolFactory` → `ServiceToolProvider`,
  `FileRootedToolFactory` → `FileRootedToolProvider`.
- **agents:** `UserToolService` like `OwnToolService`: `update`, `updateMembers`, `setEnabled` return `UserTool` and
  `delete` returns nothing; an id that is not the user's throws `NotFoundException` (was `Optional`/`boolean`).
- **agents:** `PreferenceService` is an interface in `ai.mindconnect.user.port.in` (`mc-user-api`); the class is
  `ai.mindconnect.user.service.DefaultPreferenceService`. Change the import; `new PreferenceService(repo)` →
  `new DefaultPreferenceService(repo)`.
- **agents:** `ToolRegistry` in the form of `ToolProvider`: `resolve(binding, caller)` → `resolve(ToolRequest)`
  (`new ToolRequest(binding, caller)`, `ToolRequest.of(binding)`), `resolveAll` is gone, `knownToolNames()` →
  `toolNames()`, `overridesSchema(name)` → `Optional<Schema>`, `subgroupOf(name)` → `Optional<String> subgroup(name)`,
  `connectionSpecOf/connectionProvidersOf/connectionTesterOf` → `connectionSpec/connectionProviders/connectionTester`.
  The workflow `ToolInvoker.knownToolNames()` is `toolNames()` too.
- **agents:** `remember` is an enum in Java too, `ai.mindconnect.agent.loop.domain.Remember` (`SESSION`):
  `InterruptionAnswer.remember()` → `Optional<Remember>`, `approval(id, approved, boolean)` →
  `approval(id, approved, Optional<Remember>)`; `AnswerInterruptionRequest.Remember` is gone. Stored answers say
  `"remember": "session"`, as the wire does; a migration rewrites the stored `true`.
- **workflow:** a host runs a stored workflow through the interface `WorkflowRunner` (`ai.mindconnect.workflow.run`, in `mc-workflow`): `run(WorkflowRunRequest.of(id, workflow).withParams(…).withStartedBy(user))` instead of `WorkflowRunService.run` with six positional parameters; the report types moved with it (`WorkflowRunner.RunReport`, `.Outcome`, …). A host takes the runner from the runtime (`runtime.get(WorkflowRunner.class)`), which keeps its runs in the runtime's run store and, with the access plugin, runs and resumes a stored workflow only for whoever may use it; `resume` and `traceReport` are on the interface too. The implementation `WorkflowRunService` moved to `mc-workflow-persistence` (`ai.mindconnect.workflow.persistence.run`).
- **agents:** the rest of "not there" throws `NotFoundException` too: the REST and API-service layers (files, memory, waiting messages, vector stores, templates, indexes, LLM configs), saving an MCP server one may not read, a file to ingest (`VectorStoreEditingService.ingest`, was `IllegalArgumentException`) and an unknown conversation or channel (`ConversationManager`, was `IllegalArgumentException`). The wire answer stays 404 `not_found`.
- **agents:** `VectorStoreService.get(name)` keeps answering a name nobody registered as an empty store of the default template (a chat's store is searched before its first upload; reading registers nothing); the Javadoc says so. To tell a typo from an empty store, ask `findDefinition(name)` first.
