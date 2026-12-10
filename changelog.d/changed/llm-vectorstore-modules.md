- **llm:** **the LLM area is assembled by plugins like the rest — breaking for library users.**
  The new `mc-llm-management` holds the config, price and cost services
  (`LlmConfigService`, `LlmPriceService`, `LlmCostService`, now interfaces in
  `mc-llm-management-api`), the stores in memory and the `llm-configs` plugin;
  the file and Postgres stores moved to `ai.mindconnect.llm.management.adapter.file|pg`
  with the plugins `llm-configs-file` and `llm-configs-pg`. `LlmGatewayBuilder`,
  the gateway app and the starters install the same plugins and read
  `mindconnect.persistence.llm-configs.kind`, else `mindconnect.persistence.kind`;
  the gateway app's `mindconnect.llm.persistence` is gone (`MC_LLM_GATEWAY_PERSISTENCE`
  sets it there). Renamed: `getPrices`, `findPrice`, `getCost`/`getCosts`,
  `LlmCallListener.NONE`, `StandardLlmModelBundle`, `RetryPolicy`, `RateLimit`;
  `LlmScopeSupplier` gave way to `mc-scope`'s `TenantScope`. The embedding and
  transcription gateways take the config name in their request
  (`LlmEmbeddingGatewayRequest`, `LlmTranscriptionGatewayRequest.configName`), as
  chat does. Every store lists configs by name, then id. Stored data is unchanged.
