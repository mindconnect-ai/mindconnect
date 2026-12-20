---
title: LLM configuration reference
sidebar_position: 8
---

# LLM configuration reference

An **LLM config** tells an agent which model to call and how to authenticate.
Each agent references one by name (`modelSettings.model` of its definition, formerly `llmConfigName`). The same configs ship with
both the Admin UI and the CLI, under `initial-data/llm-configs/` of
`agents/platform/mc-agent-seeds`; the Admin UI adds `embeddings`,
`openai-embeddings`, `speech-to-text`, `text-to-speech` and the three `assemblyai-*` configs in its own
resources.

You select a model per agent by setting its `modelSettings.model` to one of these.

:::tip
For *managing* configs in the Admin UI (create / edit / test, and how API keys
resolve from environment variables), see
[Admin UI → LLM Configs](./admin-ui/llm-configs.md).
:::

## Supported providers

| Config | Provider | Default model | Auth / endpoint env vars |
|--------|----------|---------------|--------------------------|
| `claude-default` | Anthropic | `claude-sonnet-4-6` | `ANTHROPIC_API_KEY` |
| `claude-haiku-default` | Anthropic | `claude-haiku-4-5` | `ANTHROPIC_API_KEY` |
| `openai-default` | OpenAI | `gpt-6-luna` | `OPENAI_API_KEY` |
| `azure-openai-default` | Azure OpenAI | deployment `gpt-4o` | `AZURE_OPENAI_API_KEY`, `AZURE_OPENAI_ENDPOINT`, `AZURE_OPENAI_DEPLOYMENT` |
| `gemini-default` | Google Gemini | `gemini-2.0-flash` | `GEMINI_API_KEY` |
| `lm-studio-default` | LM Studio (local) | `openai/gpt-oss-120b` | none — local server at `http://localhost:1234` |
| `gemma-reader` | LM Studio (local) | `google/gemma-4-e4b` | none — a small local model for page-reading sub-agents, `GEMMA_MODEL` to override |
| `agent-default` | alias → `openai-default` | — | whatever the target needs; the default every bundled agent uses |
| `embeddings` | LM Studio (local), `EMBEDDING` | `text-embedding-nomic-embed-text-v1.5` | none — `EMBEDDING_BASE_URL`, `EMBEDDING_MODEL` to override |
| `openai-embeddings` | OpenAI, `EMBEDDING` | `text-embedding-3-small` | `OPENAI_API_KEY`, `OPENAI_EMBEDDING_MODEL` |
| `speech-to-text` | OpenAI, `SPEECH_TO_TEXT` | `whisper-1` | `OPENAI_API_KEY`, `SPEECH_TO_TEXT_BASE_URL`, `SPEECH_TO_TEXT_MODEL` |
| `assemblyai-speech-to-text` | AssemblyAI, `SPEECH_TO_TEXT` | `assemblyai-stt-3-7` | `ASSEMBLYAI_API_KEY`, `ASSEMBLYAI_BASE_URL`, `ASSEMBLYAI_SPEECH_TO_TEXT_MODEL` — not used unless `speech-to-text` points at it |
| `assemblyai-voice-speech-to-text` | AssemblyAI Sync STT, `SPEECH_TO_TEXT` | `universal-3-6-pro` | `ASSEMBLYAI_API_KEY`, `ASSEMBLYAI_SYNC_BASE_URL` — one call per utterance, for the voice conversation once it is pointed there |
| `text-to-speech` | OpenAI, `TEXT_TO_SPEECH` | `gpt-4o-mini-tts`, voice `nova` | `OPENAI_API_KEY`, `TEXT_TO_SPEECH_BASE_URL`, `TEXT_TO_SPEECH_MODEL` |
| `assemblyai-text-to-speech` | AssemblyAI, `TEXT_TO_SPEECH` | `assemblyai-tts-1-1` | `ASSEMBLYAI_API_KEY`, `ASSEMBLYAI_TTS_BASE_URL`, `ASSEMBLYAI_TEXT_TO_SPEECH_MODEL` — not used unless an agent, `mindconnect.voice.text-to-speech` or `text-to-speech` points at it |

:::info `agent-default` is the default
Every bundled agent references **`agent-default`**. It is an alias, not a
provider config of its own: out of the box it delegates to `openai-default`,
so the agents work as soon as `OPENAI_API_KEY` is set. To move all of them to
another provider at once, repoint the alias — edit `delegatesTo` in
`agent-default.json` or in the Admin UI (for example to `claude-default`, or
to `lm-studio-default` for a fully local setup). To move a single agent,
change its `modelSettings.model` instead.
:::

## Anatomy of a config

```json title="llm-configs/claude-default.json"
{
  "name": "claude-default",
  "provider": "ANTHROPIC",
  "model": "${CLAUDE_MODEL:claude-sonnet-4-6}",
  "baseUrl": "https://api.anthropic.com",
  "apiKey": "${ANTHROPIC_API_KEY}",
  "contextWindowTokens": 200000,
  "capabilities": ["TOOL_CALLING", "VISION", "DOCUMENTS"],
  "additionalParams": {
    "thinking": "adaptive",
    "effort": "high"
  },
  "rateLimit": { "maxConcurrentRequests": 3 },
  "retry": {
    "enabled": true,
    "maxAttempts": 5,
    "baseBackoffMillis": 2000,
    "maxBackoffMillis": 30000
  }
}
```

| Field | Meaning |
|-------|---------|
| `provider` | `ANTHROPIC`, `OPENAI`, `OPENAI_CHAT_COMPLETIONS`, `AZURE_OPENAI`, `GOOGLE_GEMINI`, `LM_STUDIO`, `GROQ`, `OLLAMA`, `MISTRAL`, `DEEPSEEK`, `XAI` (Grok), `MOONSHOT` (Kimi), `TOGETHER`, `OPENROUTER`, `PERPLEXITY`, `FIREWORKS`, or `ASSEMBLYAI` (speech to text and text to speech only) |
| `model` | Model id. `${VAR:default}` reads an env var with a fallback |
| `baseUrl` | API endpoint. Optional: each provider knows its own (`LlmModelProvider.defaultBaseUrl()`), so set it only for a proxy, a local server, or an Azure resource |
| `apiKey` | API key, usually injected from an env var |
| `contextWindowTokens` | Token budget used to size the working-memory window |
| `capabilities` | What the model reads and does — `TOOL_CALLING`, `VISION`, `DOCUMENTS`, `AUDIO_INPUT`. Vision and documents decide whether an image or PDF reaches the model as content or as a placeholder. Omitted: the provider's default applies |
| `additionalParams` | Provider-specific options — Anthropic `thinking` / `effort`, `reasoning_effort` on every OpenAI-compatible provider |
| `rateLimit` | Optional — cap concurrent requests |
| `retry` | Optional — automatic retry with backoff |
| `fallbackModels` | Optional — other configs, by name, to switch to when this one is rate-limited (see [rate limits and fallbacks](./llm-gateway.md#rate-limits-and-fallbacks)) |

What a config **costs** is not part of it: prices are their own entity, one per
config, model and validity period — a price applies only to calls the config
served with that model, so a changed `model` (or a `${VAR}` that now resolves
to another one) never inherits the old model's rates — maintained in the admin UI's
[Pricing section](./admin-ui/llm-configs.md#pricing) and stored beside the
configs (`system/llm-prices/`, or `mc_llm_price` on Postgres). What a
session's calls cost at those prices is shown in the admin UI and computed by
`LlmCostService` (see [What a session used, and what it cost](./sessions.md#what-a-session-used-and-what-it-cost)).

## Setting API keys

Export the relevant variable before starting the Admin UI or CLI. For example:

```bash
export ANTHROPIC_API_KEY=sk-ant-...
# or
export OPENAI_API_KEY=sk-...
```

Local providers (`lm-studio-default`, `gemma-reader`, `embeddings`) need no
key — just a running LM Studio instance. `agent-default` needs whatever its
target needs: `OPENAI_API_KEY` as shipped.

## Providers without a bundled config

Not every supported provider ships a seed config — there is nothing to seed but
a model name and a key. Create one in the Admin UI (the base URL fills itself
in, the model list loads once the key is there) or drop a JSON file next to the
others:

```json title="llm-configs/grok.json"
{
  "id": "00000001-0000-0000-0000-000000000020",
  "name": "grok",
  "provider": "XAI",
  "model": "${XAI_MODEL:grok-4}",
  "apiKey": "${XAI_API_KEY}",
  "defaultTemperature": 0.7,
  "maxOutputTokens": 8192,
  "contextWindowTokens": 256000
}
```

The same shape works for `MOONSHOT` (Kimi — set `baseUrl` to
`https://api.moonshot.cn` for the mainland-China endpoint), `DEEPSEEK`,
`MISTRAL`, `GROQ` and the rest: leave `baseUrl` out and the provider's own
endpoint applies.

## Adding your own

Drop a new JSON file into `initial-data/llm-configs/`, give it a unique `name`,
and reference that name from an agent's `modelSettings.model`. In the Admin UI you can
also create and edit configs from the **LLM Configs** screen.

## In a Spring Boot application

An application on the Spring starter (`mc-agent-starter-bundle`) can state its configs in
`application.yaml`, under `mindconnect.llm.configs`, one entry per config, keyed by its name. They are
read beside the stored configs (admin UI, seeds, REST API, code) and never written to the store. Every
key but the provider and the model is optional and has the same default as in `LlmConfig.of(name, provider, model)`:

```yaml title="application.yaml"
mindconnect:
  llm:
    # The config a new agent gets when none is chosen (optional, see below).
    default-config: luna
    configs:
      luna:
        provider: openai                # a provider id in any case, a dash for an underscore: azure-openai
        model: gpt-6-luna               # for Azure OpenAI the deployment name
        api-key: ${OPENAI_API_KEY}      # a reference, resolved at each call
        base-url: https://api.openai.com   # unset: the provider's default (Azure OpenAI has none)
        type: chat                      # chat (default), embedding, speech-to-text or text-to-speech
        default-temperature: 0.7
        max-output-tokens: 8192
        context-window-tokens: 400000
        capabilities: [tool-calling, vision, documents]   # unset: the provider's default
        additional-params:              # the provider's own settings, as in the admin form
          reasoning_effort: high
        fallback-models: [claude]       # tried in order on HTTP 429/529
        retry:                          # unset: no retry
          enabled: true
          max-attempts: 4
          base-backoff-millis: 2000
          max-backoff-millis: 30000
        rate-limit:                     # unset: no limit
          max-concurrent-requests: 3
      claude:
        provider: anthropic
        model: claude-sonnet-4-6
        api-key: ${ANTHROPIC_API_KEY}
      agent-default:
        delegates-to: luna              # an alias: it sets nothing else
```

- **Precedence.** A stored config of the same name wins over the one in the file, so a change made in
  the admin UI is not undone at the next start. An alias in one source may point at a config in the
  other.
- **Read-only.** A config of the file is listed in the admin UI marked "from the application's
  configuration (read-only)", without Edit and Delete, its key masked like every key. Saving or deleting
  it through the REST API answers 409; through `LlmConfigRepository` it throws
  `UnsupportedOperationException`. To change it, change the file, or create a config of the same name,
  which then takes its place. A bundled seed of the same name is not installed over it when a
  namespace is seeded; the admin UI's initial data updates may list it as changed, and applying it stores the
  seed, which then takes the file's place — on that click only.
- **Key references.** Spring does not resolve the `${…}` under `mindconnect.llm.configs`: the config
  keeps `${OPENAI_API_KEY}` as written, and the gateway resolves it at each call, as for a stored config
  — from the user's own variables, the namespace's, then the process environment, with
  `${NAME:fallback}` for a fallback. So the key itself never stands in a config the admin UI or the
  REST API shows. The same holds for the name, the model and the base URL; the numbers take plain
  values.
- **A provider of the application's own.** Besides ours, a config may name a provider the application
  contributes through a `Plugin` bean: an `LlmModelProvider` with its id and defaults, and an
  `LlmModelBundle` that serves its chat model under that id (and its embedding, transcription or speech model, if it has one). `mc-agent-starter-scripted-model` is one: the provider `scripted`, for
  testing a running server without a model — only with `mindconnect.llm.scripted.enabled=true`; the log warns when it is on.
- **The default config.** Every agent names its config. A new agent created in the admin UI, through
  the REST API or by a workflow step without one gets the config `mindconnect.llm.default-config`
  names, stored or stated in the file; without it, the one config of `mindconnect.llm.configs` when
  there is exactly one. Otherwise the config has to be chosen.
- **Mistakes stop the start**, naming the property: an unknown provider
  (`mindconnect.llm.configs.luna.provider 'openia' is no provider; one of …`), a missing provider or
  model, a missing base URL for Azure OpenAI, an alias with more than `delegates-to`. A name with
  characters other than lower-case letters, digits and dashes is written in brackets:
  `mindconnect.llm.configs.[My.Model].provider`.
