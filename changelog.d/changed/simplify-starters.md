- **spring:** **no runtime service is a bean any more** but `LocalManagementRuntime`, `ThreadBoundScopeSupplier`
  and `PluginRegistry`, beside the technical beans `ObjectMapper`, `JsonMapperFactory` and, under Postgres,
  `mindconnectDataSource` (the runtime's data source). Where a bean injected a service of the runtime (`SessionService`,
  `AgentManagement`, `UserService`, `NamespaceService`, `LlmConfigRepository`, `FileStore`, `Sql`, ...), inject the
  runtime and call its getter or `runtime.get(X.class)` / `runtime.find(X.class)`; for the read-checked
  `LlmConfigService` and `WorkflowDataRepository` beans, `ReadCheckedLlmConfigService.of(registry)` and
  `ReadCheckedWorkflowRepository.of(registry)`. A test replaces a service with a `Plugin` bean that provides it,
  not with a bean of the service's type. Nor are the REST API's services (`new RunningTurnApiService(runtime)`) or
  the turns' queue (`runtime.get(TaskQueue.class)`) beans. The starters declare no `Plugin` beans for the users,
  namespaces, credentials, extensions, the task queue or the database any more: the runtime installs them and
  each store chooses itself by `mindconnect.persistence.*`. `MindconnectSecurityAutoConfiguration` applies where
  mc-agent-starter-file or -postgres keeps the users, no longer on `UserRepository` beans; the workflow area's own
  stores and pool stay away wherever a `PluginRegistry` bean is.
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
- **spring:** `CurrentUserWebConfig` is now the plain class `RequestCaller` (same `requireCaller`, `Resolver`, `SignedIn`); `@Import` it no more, `ApiRestAutoConfiguration` registers it.
- **spring:** a host hands its own services to the runtime through `Plugin` beans; a `DataSource`/`EnvVarResolver`/model provider bean alone is no longer picked up.
- **spring:** the `Tool`, `@ToolMethod`, `PermissionRule`, `SkillDefinition` and `AgentDefinition` beans are found by `SpringAgentBeanPlugin` when the runtime first asks for them, not while it is built: such a bean may inject `LocalManagementRuntime`.
- **admin UI:** an extension's route reached with no namespace bound is refused with a 404 instead of let through (on a server every request is bound; only the error page is not).
- **spring:** the session starter alone decides the scope supplier: strict where a `StrictScope` bean (the namespace starter's) says so, else `mindconnect.namespace`; the namespace starter's `scopeSupplier` bean is `strictScope`, and an application's own `ScopeSupplier` with a home beside it fails the start.
- **release:** the admin UI's and the CLI's runnable jars (`-exec.jar`, with a `.sha256`) are assets of the GitHub release; Maven Central gets the libraries and the admin UI's plain jar only, no applications, demos or `mc-workflow-test` (gone from `mc-bom`).
- **runtime:** the turns' task queue is in memory unless `task-queue.persistence` is set, on every way the runtime is built; a program that builds the runtime itself and relied on the implicit file queue under file persistence sets `task-queue.persistence=file` (`mc` does).
- **spring:** the starter's plugin `application` is now `spring-json-mapper-customizers`, `llm-configs-spring-properties`, `model-bundles` and `spring-bean-fallback`, as the installed plugins list them.
- **spring:** `SpringServiceBeanPlugin(name, context, types...)` offers listed application beans to the runtime as services; the unlisted fallback for tools is to go.
- **plugins:** **the start and the close are hooks of the registry** (`RegistryHook.START`, `CLOSE`): `Plugin.start()`,
  `startWork()`, `close()`, `dependsOn()`, `PluginRegistry.require()`/`startWork()` and the builders' `workLater()` are
  gone; `build()` is `install()` and `runtime.start()`. In Spring the runtime starts before the web server opens.
  Builders take `settingSource(…)`. A plugin looks up no service while it installs; `decorate` wraps another's.
  `PluginRegistry.install(plugin)` is `add(plugin)`.
- **plugins:** **plugins of one name are alternatives** (`Plugin.implementation()`): one is installed — the only one
  or the one `preferPlugin(name, implementation)` names — else the start fails. A service two plugins `provide` fails
  the start, whoever added them; `LlmChatGateway` and `ModelGateway` are now defaults that any `provide` replaces.
- **hosts without Spring:** a runtime built with `ManagementRuntimeBuilder` gets the extensions from mc-extension-file/-pg on the class path; `AdminUi`/`ChatUi` name all missing services in one start error and mount themselves with `mountOn(UiRouter)` (`AdminScreens`, `ChatScreens`, `UiEndpointRegistrar` and the beans `adminLayout`, `chatRefusalAsToast` are gone); their css/js/img now ship in the service modules (same URLs); `AdminHost` takes no initial-data resolver.
- **moved:** `HostNamespaceResolver` to `ai.mindconnect.namespace.port.in`; `NamespacedWorkflowStoresAutoConfiguration` is `WorkflowAdminRunAutoConfiguration`; the scripted model to mc-llm-model-scripted (`ai.mindconnect.llm.model.scripted`).
