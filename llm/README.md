# llm — the LLM gateway

Talking to a model by the name of its config, and managing those configs. Usable
without the rest of mindconnect: nothing here depends on `agents/`. The APIs and our standard models need nothing of `common/` either; the gateway and
the stores take the light shared libraries (`mc-common`, and for the
stores `mc-file-repo` or `mc-jdbc`), as the conversation area does.

| Module | Depends on | What it is |
|--------|------------|------------|
| `mc-llm-model-api` | the JDK alone | the bottom of the area. What a model implements, called with an `LlmModelEndpoint` (base URL and key) and a resolved request (`LlmChatModelRequest`, `LlmTranscriptionModelRequest`, `LlmSpeechModelRequest`), never with a config: `LlmChatModel` (one per provider), `LlmEmbeddingModel`, `LlmTranscriptionModel`, `LlmSpeechModel`, and `LlmModelBundle`, the models one jar contributes, keyed by the provider's identity `LlmModelProviderId`, closed by whoever was given it (`port.out`). And every value the two layers share (`domain`): messages and content (`LlmMessage`, `LlmContent`, `MessageRole`, `ThinkingBlock`), tool definitions and calls, the streamed answer and the result (`LlmChatStreamChunk`, `LlmChatResponse`, `FinishReason`, `LlmTranscriptionResult`, `LlmSpeechResult`), `Cancellation`, `LlmTransientException`, `LlmCallEvent`; the `LlmCallListener` is in `port.out` |
| `mc-llm-gateway-api` | the model API | calling a model by a config's name: the gateways `LlmChatGateway`, `LlmEmbeddingGateway`, `LlmTranscriptionGateway`, `LlmSpeechGateway` (`port.in`), their requests `LlmChatGatewayRequest`, `LlmEmbeddingGatewayRequest`, `LlmTranscriptionGatewayRequest`, `LlmSpeechGatewayRequest`, each naming the config, and `UnknownLlmConfigException` (`domain`) |
| `mc-llm-management-api` | the model API, SLF4J | managing models: `LlmConfig`, prices, the services a screen or a REST API calls (`port.in`: `LlmConfigService`, `LlmPriceService`, `LlmCostService`), the stores they are kept in, how a stored config's secrets are resolved (`port.out`: `LlmConfigRepository`, `LlmPriceRepository`, `LlmRepositoryFactory`, `SecretResolver`), and what the admin form shows of a provider (`LlmModelProvider`, whose `providerId()` is the model API's identity) |
| `mc-llm-management` | the management API, `mc-plugin`, `mc-scope`, `mc-common` | the management itself: the services (`service`), the stores in memory (`adapter.memory`), `LlmConfigResolver` and the encrypting store, the `SecretResolver` from environment variables and the encryption key (`adapter.secret`), and the `llm-configs` plugin that installs them over the store `persistence.llm-configs.kind` names (`plugin`) |
| `mc-llm-model-standard` | the model API, `mc-jackson`, okhttp, Jackson, SLF4J | our models: OpenAI (Chat Completions and Responses), Azure OpenAI, the OpenAI-compatible servers, Claude, Gemini, embeddings, transcription and speech; each receives an endpoint and a resolved request and knows nothing of the management API; `StandardLlmModelBundle` hands out a chat model per provider, each OpenAI-compatible one bound to its provider's quirks, and `StandardLlmModelBundle.create()` brings its own HTTP client and mapper |
| `mc-llm-model-assemblyai` | the model API, `mc-jackson`, okhttp, Jackson, SLF4J | speech-to-text and text-to-speech through AssemblyAI: `AssemblyAiSyncTranscriptionModel` (Sync STT, one call, for `universal-3-6-pro`), `AssemblyAiPreRecordedTranscriptionModel` (upload, transcript, waiting for it, for the other models), `AssemblyAiSpeechModel` (`POST /v1/speech`, the whole clip as MP3 by default), and `AssemblyAiModelBundle`, which picks the transcription model by the config's model and serves both for the provider `ASSEMBLYAI` only (`transcriptionModelByProvider()`, `speechModelByProvider()`); the Spring apps take it beside the standard models, a library user adds it with `LlmGatewayBuilder.modelBundle(AssemblyAiModelBundle.create())` |
| `mc-llm-model-catalog` | the management API, okhttp, Jackson, SLF4J | asks a provider which models it serves, for the config form: `ProviderModelCatalog` and LM Studio's `LmStudioModelCatalog` |
| `mc-llm-gateway` | the three APIs, `mc-common`, SLF4J | the gateways themselves (`DefaultLlmChatGateway`, `DefaultLlmEmbeddingGateway`, `DefaultLlmTranscriptionGateway`, `DefaultLlmSpeechGateway`): route a call by config name through aliases and fallbacks, resolve the config's secrets, merge its defaults with the request's overrides once (`LlmModelRequestMapper`) and call the provider's model, with retry and rate limiting around it; implement the gateway API's ports and have none of their own. The `llm-gateway` plugin installs them over the registry's configs and `LlmModelBundle`. `LlmGatewayBundle` is all of it in one piece for a library user, over a plugin registry of its own; it closes the registry and the `LlmModelBundle`s it was given when it is closed |
| `mc-llm-builder` | the gateway, the management, the three APIs, `mc-plugin`, `mc-common`; optional: `mc-llm-model-standard`, `mc-llm-management-file`, `mc-llm-management-pg`, `mc-llm-jackson`, `mc-jackson-plugin`, `mc-jdbc-plugin` | `LlmGatewayBuilder`, the one way to put an `LlmGatewayBundle` together, installing the same plugins every host installs: configs in memory (`config(...)`), our models when `mc-llm-model-standard` is on the class path, the file store (`configDirectory(Path)`) or Postgres (`dataSource(DataSource)`); stores in memory and secrets from the process environment as defaults. A method whose optional module is missing fails at once with the artifact to add |
| `mc-llm-management-file` | the management API, `mc-common`, `mc-file-repo` | configs and prices as JSON files, one directory per namespace; the `llm-configs-file` plugin (`persistence.llm-configs.kind=file`) |
| `mc-llm-management-pg` | the management API, `mc-common`, `mc-jdbc` | configs and prices in Postgres, one JSONB document per row; the `llm-configs-pg` plugin (`persistence.llm-configs.kind=postgres`) |
| `mc-llm-jackson` | the management API, Jackson, `mc-plugin` | the stored JSON form of configs and prices, as a Jackson module, and `LlmJsonPlugin`, which contributes it to the registry's mapper |
| `mc-llm-demo` | the model API, the OpenAI Java SDK | how a library user calls a model; a chat model of one's own on the OpenAI SDK |
| `mc-llm-arch-tests` | — | the area's ArchUnit rules |

A caller needs the gateway API only (it brings the model API with it): it names a config, never a provider, model
or key. A store asks `mc-scope`'s `TenantScope` for the namespace of each
call; the agents' `ScopeSupplier` is one, a library user takes `TenantScope.local()`. The file and
Postgres stores serialise with the host's mapper, which needs `mc-llm-jackson`'s module.

## The three layers

| Word | What it is | Type |
|------|------------|------|
| Provider | the vendor: OpenAI, Anthropic … | `LlmModelProvider` (management API, with what the admin form shows); its identity alone is `LlmModelProviderId` (model API) |
| Model | the connection to one provider, speaking its protocol | `LlmChatModel`, `LlmEmbeddingModel`, `LlmTranscriptionModel`, `LlmSpeechModel` |
| Config | a stored setting for a model at a provider | `LlmConfig` |
| Gateway | the router: takes a config's name, resolves it and sends the call to the right model | `LlmChatGateway`, `LlmEmbeddingGateway`, `LlmTranscriptionGateway`, `LlmSpeechGateway` |

```
caller ── LlmChatGateway.chat(LlmChatGatewayRequest)        config name, messages, tools, overrides
             │  DefaultLlmChatGateway                       name → config, alias, fallback, secrets,
             │                                              rate limit, retry; merges defaults and overrides
             ▼
          LlmChatModel.chatStreaming(LlmModelEndpoint,       base URL and key
                                     LlmChatModelRequest)    model, messages, tools, temperature,
             │                                              output limit, parameters — all resolved
             ▼
          the provider's HTTP API
```

A model never sees a config: what routes a call (alias, fallback, retry, rate limit)
stays in the gateway. The ArchUnit and POM rules of `mc-llm-arch-tests` hold the order:
the model API on the JDK alone, the gateway API and the management API on it side by side,
the standard models on the model API alone.
