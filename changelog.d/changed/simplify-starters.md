- **spring:** **fewer runtime services as beans.** The starters lift into the application context only the
  runtime's services some bean injects, listed in one place (`RuntimeExports` of `mc-agent-starter-session`).
  These are no longer beans; get each from the runtime, `runtime.get(X.class)` (on a `LocalManagementRuntime` or
  the `PluginRegistry` bean): `MemoryCompaction`, `ToolActivation`, `WorkingDirBrowser`, `WorkingDirPolicy`,
  `UserHome`, `TodoListService`, `UserMemoryService`, `UserSkillDirectory`, `ToolRepository`, `LlmPriceService`,
  `LlmCostService`, `LlmEmbeddingGateway`, `LlmEmbeddingModel`, `DefaultLlmChatGateway`, `NamespaceRepository`,
  `UserToolRepository`, `NotificationRepository`, `PreferenceRepository`, `ConnectionRepository`,
  `OAuthProviderRepository`, `OAuthProviderContributions`, `OAuthFlow`, `ExtensionActivationRepository`,
  `InstalledSeedRepository`, `BrandActivationRepository`, `RegistrySourceRepository`, `RegistryClient`,
  `UserToolService`, `UserToolSource`, `ConnectionService`. The workflow starter's own workflow store beans are
  gone: the runtime's exported stores always took their place.
- **spring:** **every starter reads `mindconnect.persistence.kind` as the runtime does** (formerly
  `mindconnect.persistence`, default `file`): a value in other case or with blanks around it, which the runtime
  accepted but the starters' conditions did not, now picks the same stores everywhere.
