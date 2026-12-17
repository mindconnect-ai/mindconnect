---
title: LLM gateway
sidebar_position: 4
---

# LLM gateway

The LLM gateway (`mc-llm-gateway`) is the layer that turns a provider-agnostic
chat request into a streamed completion from a concrete LLM provider. The rest
of the runtime never talks to OpenAI or Anthropic directly — it depends on the
gateway's ports, and the gateway routes each call to the right provider based on
configuration.

## What it is

It is a **library** (a plain `jar`), not a server. The main ports:

- **`LlmChatGateway`** (in-port) — what callers use to stream a chat
  completion: they send an `LlmChatGatewayRequest` with a config's name, the
  messages, the tools and what this call wants differently (temperature,
  output limit, provider parameters).
- **`LlmEmbeddingGateway`** (in-port) — embeddings, used by the vector store:
  an `LlmEmbeddingGatewayRequest` with a config's name and the texts.
- **`LlmTranscriptionGateway`** (in-port) — speech to text, since 0.5.3: hand
  over one recording with a config's name (`LlmTranscriptionGatewayRequest`), get one
  transcript (`LlmTranscriptionResult`). Routing works as it does for chat, so
  an alias is followed. A recording as a job on the task queue is the management runtime's
  `TranscriptionService` (`mc-agent-plugin-llm`, `runtime.get(TranscriptionService.class)`):
  `submit(TranscriptionSubmission.of(audio, filename))` queues it, `findTranscription(id, wait)` reads it,
  and `listen(id, afterSeq, (event, sequence) -> …)` hands over each `TranscriptionEvent` with its
  sequence number — the `afterSeq` of the next call, so a dropped connection resumes without a gap.
- **`LlmSpeechGateway`** (in-port) — text to speech, the other direction: a
  text with a config's name (`LlmSpeechGatewayRequest`), back comes the encoded
  audio (`LlmSpeechResult`), aliases followed. Used by
  [voice conversations](./voice.md).
- **`LlmChatModel`** (out-port) — the connection to one provider; an
  `LlmModelBundle` hands out one per provider it serves, by the provider's id
  (`chatModels()`), and the same for the other kinds: `embeddingModels()`,
  `transcriptionModels()`, `speechModels()`. A config goes to the model its provider's id names.
  A model is called with an `LlmModelEndpoint` (base URL and key) and an
  `LlmChatModelRequest` whose values are all resolved; it never sees a config.
- **`LlmTranscriptionModel`**, **`LlmSpeechModel`** and **`LlmEmbeddingModel`**
  (out-ports) — the same for speech-to-text, text-to-speech and embeddings, each
  called with an endpoint and its own request (`LlmTranscriptionModelRequest`,
  `LlmSpeechModelRequest`, `LlmEmbeddingModelRequest`).
  `OpenAiTranscriptionModel` calls the OpenAI-compatible
  `/v1/audio/transcriptions` endpoint, which OpenAI, Groq and a local Whisper
  server all speak; `OpenAiSpeechModel` calls `/v1/audio/speech`.
- **`LlmConfigRepository`** (out-port) — where configs are stored;
  `LlmCallListener` lets you observe every call (wire traces).

Between them sits the routing layer:

```
caller → LlmChatGateway (DefaultLlmChatGateway) → LlmChatModel of the config's provider → provider
caller → LlmTranscriptionGateway (DefaultLlmTranscriptionGateway) → LlmTranscriptionModel → provider
caller → LlmSpeechGateway (DefaultLlmSpeechGateway) → LlmSpeechModel → provider
```

`DefaultLlmChatGateway` takes the config name of the request — for an agent the
one its definition names —, finds the matching `LlmConfig` (provider, model, endpoint, credentials, default params), resolves
its secrets, lays the request's overrides over the config's defaults once, and
hands the resulting endpoint and request to the chat model registered for that
provider. Every call is streamed — chunks arrive in order and end with a single
`Done`.

## Rate limits and fallbacks

A provider answering **HTTP 429** (rate limit) or **529** (overloaded) is
handled in three steps, each configured on the [LLM config](./llm-config-json.md)
itself:

1. **Stay under the limit** — `rateLimit.maxConcurrentRequests` caps how many
   calls for that config are in flight at once, which is what keeps a
   `run_agents` fan-out from producing the 429 in the first place.
2. **Wait it out** — the `retry` block retries with exponential backoff, and a
   `Retry-After` header from the provider always wins over the computed wait.
3. **Move on** — `fallbackModels` names other configs, in order. When the
   retries are used up, the same request is re-routed at the next one until a
   model answers:

   ```json title="llm-configs/claude-default.json"
   "fallbackModels": ["openai-default", "gemini-default"]
   ```

   A fallback is usually a config at a *different provider* — its rate limit is
   a different limit — but it can be any config, including an alias. Names that
   match no config are skipped, and a list that circles back to the primary
   never calls it twice. With no fallbacks named, the rate-limit error reaches
   the caller.

A fallback is only taken **before anything has streamed**. Once the first chunk
has reached the caller, switching models would duplicate a partial answer, so
the error propagates instead. Providers report 429/529 before any content, so in
practice the whole chain happens before the user sees a single token.

### What a rate limit looks like in the log

Every 429/529 is logged by the model with the provider, the model, the provider's
`Retry-After` hint and the provider's own error body; the retry and the gateway
then log what happens next, each naming the config:

```
WARN  LLM RATE LIMIT (HTTP 429) from Anthropic — model 'claude-sonnet-4-6', Retry-After 20 s
      — provider said: {"type":"error","error":{"type":"rate_limit_error",…}}
WARN  LLM rate limit (HTTP 429) for config 'claude-default'
      (model claude-sonnet-4-6), attempt 1/4 — retrying in 20000 ms (provider Retry-After)
WARN  LLM rate limit (HTTP 429) exhausted after 4 attempt(s) for config 'claude-default'
      (model claude-sonnet-4-6) — no attempt left
WARN  LLM rate limit HTTP 429 on config 'claude-default' (model claude-sonnet-4-6)
      — falling back to 'openai-default' (model gpt-6-luna), fallback 1 of 2
INFO  LLM fallback succeeded: config 'openai-default' (model gpt-6-luna)
      answered for rate-limited 'claude-default'
```

A config with neither retries nor fallbacks logs
`retry is off and no fallback models are configured; the call fails` instead — the part worth
grepping for: it is the case an admin can fix from the Admin UI. A 529 reads
`LLM OVERLOADED (HTTP 529)` in the first line.

## Implementations

### Chat models

| Chat model | Providers it serves |
|---------|---------------------|
| `ClaudeChatModel` | Anthropic (Claude) |
| `OpenAiResponsesChatModel` | OpenAI itself (`OPENAI`), through the Responses API (`/v1/responses`) |
| `OpenAiCompatibleChatModel` | OpenAI through Chat Completions (`OPENAI_CHAT_COMPLETIONS`) and every OpenAI-compatible API — LM Studio, Groq, Ollama, Mistral, DeepSeek, xAI (Grok), Moonshot (Kimi), Together, OpenRouter, Perplexity, Fireworks |
| `AzureOpenAiChatModel` | Azure OpenAI |
| `GeminiChatModel` | Google Gemini |

The `StandardLlmModelProvider` enum lists all wired providers: `OPENAI`,
`OPENAI_CHAT_COMPLETIONS`, `ANTHROPIC`,
`AZURE_OPENAI`, `GOOGLE_GEMINI`, `GROQ`, `OLLAMA`, `MISTRAL`, `DEEPSEEK`,
`XAI` (Grok), `MOONSHOT` (Kimi), `TOGETHER`, `OPENROUTER`, `PERPLEXITY`,
`FIREWORKS`, `LM_STUDIO`, and `ASSEMBLYAI`, which only transcribes and speaks. Each constant also carries the provider's own
endpoint, so a config may leave `baseUrl` out. AssemblyAI is no OpenAI-compatible API: its
`AssemblyAiSyncTranscriptionModel` (Sync STT, for the model `universal-3-6-pro`) and
`AssemblyAiPreRecordedTranscriptionModel` (every other model) and `AssemblyAiSpeechModel` (text to
speech) live in `mc-llm-model-assemblyai`, and its host follows the interface, so the provider has no
default base URL. Its `AssemblyAiModelBundle` serves them for that provider alone
(`LlmModelBundle.transcriptionModels()`, `speechModels()`); the gateway sends a
speech-to-text or text-to-speech config of `ASSEMBLYAI` there, and one of any of our other providers to the
OpenAI-compatible model the standard bundle keys under each of them. A provider of one's own gets an embedding,
transcription or speech model only from a bundle that names it.
The Spring apps take the bundle beside our standard models; with `LlmGatewayBuilder`, add
`.modelBundle(AssemblyAiModelBundle.create())`. Everything but OpenAI, Anthropic,
Azure OpenAI and Gemini is served by the OpenAI-compatible chat model, which the apps
register as the default for the whole enum — so another compatible vendor is
one enum constant, not new wiring.

OpenAI itself goes through the Responses API rather than Chat Completions:
from gpt-5.6 on, OpenAI refuses function tools together with reasoning on
Chat Completions. The chat model is stateless (`store: false`) — the history
travels in every request, so memory strategies work as with any provider — and
asks for `reasoning.encrypted_content`: each reasoning item comes back as a
`ThinkingBlock` of type `reasoning` and is replayed in front of the tool calls
it led to. A config's `reasoning_summary` (`auto` by default, `concise`,
`detailed`, `none`) picks the readable summary shown in the chat; OpenAI hands
summaries only to verified organizations, so `none` is the setting for one it
refuses.

A config that has to stay on Chat Completions — a proxy that knows nothing
else, or a comparison — picks `OPENAI_CHAT_COMPLETIONS` instead: same endpoint
host, same models, the OpenAI-compatible chat model. From gpt-5.6 on, tools and
reasoning do not go together there.

### Decorator chat models

Two steps inside the gateway wrap the call to the chat model to add cross-cutting
behaviour without the models knowing about it — they read the config, which a
model never sees:

- **`RetryingLlmChatModel`** — retries transient failures (per the **LLM
  config's** `retry` block; no block means no retry).
- **`ThrottlingLlmChatModel`** — enforces rate limits (per the LLM config's
  `rateLimit` block).

Switching to another model is *not* such a step: a fallback means a different
config, possibly at a different provider, so it lives one level up in
`DefaultLlmChatGateway`, which is the layer that maps a name to a config and a
chat model.

You don't compose them by hand: `DefaultLlmChatGateway` wraps every call as
`Throttling( Retrying( the provider's chat model ) )`.

## Configuration

A chat model is selected per agent through its `modelSettings.model`, which points at an
[LLM config](./llm-config-json.md). Switching model or provider — Claude to
GPT to a local LM Studio model — is a config change, never a code change. See
the [LLM configs reference](./llm-configs-reference.md) for every field.

## Running it as a separate server

In the agent servers the gateway runs **in-process**: it is a library linked
into them, so an LLM call is a method call, not a network hop.

`mc-llm-gateway-app` serves the same gateway on its own, over REST and SSE: chat
with a model by the name of its config, with the same routing, fallbacks, retry
and throttling, and manage configs and prices, all under
`/api/ns/{namespace}/…`. The provider credentials then stay on that server. It
serves chat only, keeps its configs in Postgres and has no security of its own:
run it only where nobody else can reach it.

```bash
mvn -f llm/mc-llm-gateway-app/pom.xml spring-boot:run    # port 8095
```

Its [README](https://github.com/mindconnect-ai/mindconnect/blob/main/llm/mc-llm-gateway-app/README.md)
has the endpoints and settings. The agent servers do not call it.
