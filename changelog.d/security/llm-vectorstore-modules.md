- **llm:** **an LLM config's API key no longer leaves the server.** `GET /api/llm-configs`
  and the gateway app's config endpoints answered with the stored key; they now show
  `***`, and a config saved back with `***` keeps the key it had. `ApiKeyCreds`
  no longer prints its key in `toString()`.
