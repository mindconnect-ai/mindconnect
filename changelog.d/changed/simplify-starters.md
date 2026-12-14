- **spring:** **fewer runtime services as beans.** The starters lift into the application context only the
  runtime's services some bean injects, listed in one place (`RuntimeExports` of `mc-agent-starter-session`).
  These are no longer beans; get each from the runtime, `runtime.get(X.class)` (on a `LocalManagementRuntime` or
  the `PluginRegistry` bean): `MemoryCompaction`, `ToolActivation`, `WorkingDirBrowser`, `WorkingDirPolicy`,
  `UserHome`, `TodoListService`, `UserMemoryService`, `UserSkillDirectory`, `ToolRepository`, `LlmPriceService`,
  `LlmCostService`, `LlmEmbeddingGateway`, `LlmEmbeddingModel`, `DefaultLlmChatGateway`, `NamespaceRepository`,
  `UserToolRepository`, `NotificationRepository`, `PreferenceRepository`, `ConnectionRepository`,
  `OAuthProviderRepository`, `OAuthProviderContributions`, `OAuthFlow`, `ExtensionActivationRepository`,
  `InstalledSeedRepository`, `BrandActivationRepository`, `RegistrySourceRepository`, `RegistryClient`,
  `UserToolService`, `UserToolSource`, `ConnectionService`, `LlmTranscriptionGateway`, `LlmSpeechGateway`,
  `ExtensionAudit`, `ContributionChecker`. Nor are
  the REST API's services (`AgentApiService`, `SessionApiService`, `RunningTurnApiService`, ... of
  `mc-agent-api-service`) and the voice endpoint's `VoiceConfig` and `VoiceContext`: build one from the runtime,
  `new RunningTurnApiService(runtime)`. The workflow starter's own workflow store beans are
  gone: the runtime's exported stores always took their place. Nor is the turns' queue (`LocalTaskQueue`,
  bean `taskQueue`): `runtime.get(TaskQueue.class)`. The starters declare no `Plugin` beans for the users,
  namespaces, credentials, extensions, the task queue or the database any more: the runtime installs them and
  each store chooses itself by `mindconnect.persistence.*`. The `namespaceService` bean comes with
  mc-agent-starter-namespace only. Under Postgres the `mindconnectDataSource` bean is the runtime's pool;
  a `DataSource` bean of the application's own takes its place and then needs no `mindconnect.datasource.url`.
- **spring:** **the extensions, the agent registry, the workflow plugins and the namespace tool paths are found on
  the class path** through their starters, no longer `Plugin` beans (`extensionPlugin`, `projectWorkflowPlugin`,
  `ingestionWorkflowPlugin`, `namespaceToolPaths`; `registryPlugins` is now `registryHost`); the beans
  `workflowAgentInvoker`, `workflowToolInvoker` and `vectorStorePurge` are gone. The registry's sources follow
  `mindconnect.persistence.registries.kind` like every store (under `memory` they are kept in memory). The
  start-up work (tools bound, turns resumed, stored secrets rewritten) is one bean, `runtimeStart`, in place of
  `toolWarmUp`, `runtimeWork` and `storedSecretRewrite`.
- **spring:** **every starter reads `mindconnect.persistence.kind` as the runtime does** (formerly
  `mindconnect.persistence`, default `file`): a value in other case or with blanks around it, which the runtime
  accepted but the starters' conditions did not, now picks the same stores everywhere.
- **admin and chat UI:** **`AdminUi` and `ChatUi` are the UI's only service beans.** Their screens are no beans
  any more and reach the router through `endpoints()`; a host gets a screen, the `AdminLayoutFactory`, the
  `NamespaceOnboarding`, the `NamespaceSeeding` or the `InitialDataUpdateService` from the `AdminUi` bean
  (`adminUi.shellAdminUi().adminLayoutFactory()`) and a chat screen from the `ChatUi` bean, and asks for
  `AdminUi`/`ChatUi` where it asked for one of them to see whether the UI is there. A module adds its own screens
  to the admin UI with an `AdminEndpointContribution` bean, as the registry and MCP gateway screens do.
