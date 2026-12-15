- **llm:** **the LLM area is assembled by plugins like the rest.** `mc-llm-management` holds the config, price
  and cost services (`LlmConfigService`, `LlmPriceService`, `LlmCostService`, interfaces in
  `mc-llm-management-api`); the file and Postgres stores are the plugins `llm-configs-file` and `llm-configs-pg`,
  chosen by `mindconnect.persistence.llm-configs.kind`, else `mindconnect.persistence.kind`. The embedding and
  transcription gateways take the config name in their request, as chat does. Stored data is unchanged.
