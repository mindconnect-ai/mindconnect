---
title: LLM Configs
sidebar_position: 2
---

# LLM Configs

The **LLM Configs** section manages the model configurations agents use. For the
list of bundled configs and every field, see the
[LLM configuration reference](../llm-configs-reference.md).

## Create, edit, delete

- **New LLM Config** — add a provider/model configuration.
- **Edit** — change fields on an existing config.
- **Delete** — remove a config.
- **Pricing** — what each model costs through the config, per period; see [Pricing](#pricing).

A config has a `name`, `provider`, `model`, `baseUrl`, `apiKey`,
`contextWindowTokens`, and optional `additionalParams`, rate-limit and retry
settings.

Picking the **provider** fills the **Base URL** in with that provider's own
endpoint — `https://api.mistral.ai` for Mistral, `https://api.groq.com/openai`
for Groq, `http://localhost:11434` for Ollama — so nobody has to look it up.
Switching provider replaces a URL that is still the previous provider's
default; a URL you typed yourself (a proxy, a compatible host) is left alone.
Azure OpenAI is the exception: its endpoint is your own resource, so the field
stays empty for you to fill in.

The **Model** field is then a dropdown of the models that endpoint actually
serves, read live: LM Studio through its native API, every other provider
through its `/v1/models` listing (Anthropic and Gemini through their
equivalents). Only the models that fit the config type are offered — a
text-to-speech config gets the speech models (`tts-1`, `gpt-4o-mini-tts`), which
a chat config does not; image, moderation, realtime and legacy completion
models, which no config can call, are left out — and a model the provider no longer lists stays
selectable so that opening the form never drops it. The listing needs the API
key (except at OpenRouter, whose catalog is public, and at local servers), so
entering one reloads the list — as does changing the base URL. When a provider cannot be asked, the field falls
back to free text with the reason in its hint ("the API key is not accepted",
"this endpoint serves no model list"), so typing an id always remains possible.
Azure OpenAI stays free text: its configs name a *deployment*, which is your
own name for a model.

The form also covers:

- **Type** — `Chat`, `Embedding` (embedding configs power the vector store),
  `Speech to text` (since 0.5.3: a Whisper-style model that turns a
  recording into text) or `Text to speech` (a model that speaks a text, used
  by [voice conversations](../voice.md)). Only chat configs have sampling
  settings; a speech-to-text config takes its language, prompt and response
  format from the provider parameters, a text-to-speech config its voice,
  response format, instructions and speed;
- **Capabilities** (chat configs) — what the model reads and does: tool
  calling, vision (images), documents (PDF), audio input. Vision and documents
  steer the runtime: an image or PDF sent with a message reaches the model as
  a picture or document when the config has the capability, as a placeholder
  line when it does not. A config that has never declared any shows its
  provider's default preselected; saving the form pins that set;
- **Fallback models (on rate limit)** (chat configs) — other chat configs
  (or aliases of one, shown with their target), picked from the list, that a
  rate-limited call moves on to in order: when the
  provider answers 429 (or 529, overloaded) and the retries are used up, the
  same request is re-sent through the next one. Pick a config at another
  provider — its limit is a different limit. Nothing picked means the call
  fails with the rate-limit error. See
  [rate limits and fallbacks](../llm-gateway.md#rate-limits-and-fallbacks);
- **alias mode** — *Delegates To* forwards the config to another one by name;
- **Temperature** and **Max Output Tokens**;
- provider-specific extra parameters, rendered from the provider catalog;
- an **Encrypt** button next to the API-key field for literal keys.

An alias works for a speech-to-text config like for any other: set
*Delegates To* and every caller naming the alias lands on the config behind
it, the Test dialog included — it asks for a recording when the config at the
end of the chain is a speech one.

A fresh installation is seeded with a `speech-to-text` config: OpenAI's
`whisper-1` behind `${OPENAI_API_KEY}`. Point `SPEECH_TO_TEXT_BASE_URL` at
Groq or a local Whisper server to use it without an OpenAI key, and
`SPEECH_TO_TEXT_MODEL` at another model — the seed pins no response format,
so switching the model cannot collide with one. A second one,
`assemblyai-speech-to-text`, transcribes with AssemblyAI behind
`${ASSEMBLYAI_API_KEY}`; nothing uses it until `speech-to-text` is pointed at
it (see [Voice conversations](../voice.md#assemblyai)). A third,
`assemblyai-voice-speech-to-text`, uses AssemblyAI's one-call Sync STT model
`universal-3-6-pro`, made for the voice conversation. The provider
`ASSEMBLYAI` is offered for speech-to-text and text-to-speech configs only,
with a fixed model list per type; for speech-to-text its model decides the
interface and, with an empty Base URL, the host.

It is also seeded with a `text-to-speech` config: OpenAI's `gpt-4o-mini-tts`
with the voice `nova`, behind the same key. `TEXT_TO_SPEECH_MODEL` and
`TEXT_TO_SPEECH_BASE_URL` move it elsewhere; the voice is a provider
parameter in the form. A second one, `assemblyai-text-to-speech`, speaks with
AssemblyAI's `assemblyai-tts-1-1` behind `${ASSEMBLYAI_API_KEY}`; nothing
uses it until an agent or `text-to-speech` is pointed at it (see
[Voice conversations](../voice.md#assemblyai-speaking)).

## Who may pick it {#access}

The form's **Access** field — *Everyone in the namespace* or *Selected groups
and people* — decides who may pick the config as a model: the chat's model
picker lists only the configs a user may use, and switching a chat or a
Responses API call to another one is refused. A stored agent still runs on
its own model for whoever may use the agent, and the system's own calls
(titles, summaries, embeddings, voice, fallbacks, the Test dialog) are not
asked. A config of the application's configuration has no form: its detail's
**Access** button opens the same in a dialog. Renaming a config takes its
grants along, deleting it removes them. See
[Groups and grants](../permissions.md#groups-and-grants).

## Pricing {#pricing}

Under a config's fields — on its detail view and on its edit form — sits a
**Pricing** section: what a model costs through this config, one row per
**price period**, because rates change.

A price is for **one config and one model**. A config's model changes over
time: someone edits it, or it is a placeholder such as
`${OPENAI_MODEL:gpt-6-luna}` and the variable is set to another model. A
price therefore names the model it is for, and **a price applies only to calls
this config served with that model** — calls of another model stay unpriced
rather than being charged at the wrong rate. One config can carry prices for
every model it serves or has served; the table has a **Model** column and
lists each model's periods together, oldest first.

Each period has

- **Model** — the model as the provider names it, the name a call reports:
  `gpt-6-luna`, `claude-sonnet-4-6`. It is compared ignoring case. The dialog
  prefills it with the model the config serves now, a `${VAR:default}`
  placeholder resolved exactly as the server resolves it for a call; any other
  name may be typed — a model the config served before, or one it is about to;
- **Valid from** — the first day (UTC) the price applies, inclusive;
- **Valid to** — the first day it no longer applies, exclusive. Empty means
  *until further notice*, so the current price usually has none; when the rate
  changes, give the old period an end on the day the new one starts;
- **Currency** — a three-letter ISO code, `USD` unless you say otherwise;
- **Input**, **Output** and **Cached input per 1M tokens** — decimal rates per
  million tokens. Cached input is input the provider read from its prompt
  cache (OpenAI reports it on its own, Anthropic when prompt caching is used);
  leave it empty and cached input is priced as input.

**Add price…** and each row's **Edit** open a small dialog of their own, and
**Remove** deletes a period. The section is a separate form with its own
endpoints (`/admin/llm-configs/{id}/prices…`): a price is its own entity,
not a field of the config, so saving the config form never touches it. The
table marks the period of each model valid today as *current*, the others as
*past* or *upcoming*.

Rules checked on save — a refused save keeps the dialog open with the reason:

- a price **names its model**;
- the periods of one config and model **must not overlap** — the message names
  the period that is in the way. Periods of different models of one config are
  independent;
- an **alias has no prices**: its calls are served by the config it points at
  and cost what that one costs, so an alias's section just says *Priced by
  &lt;target&gt;*.

A price names its config. **Renaming** the config in the form takes its prices
along, each with its model; **deleting** it deletes them, so a new config of the
same name starts unpriced. A config removed another way (the REST API, a file
deleted by hand) leaves its prices behind — harmless, since nothing asks for
that name, and visible again on a new config of that name.

The prices are stored per namespace like the configs: a file per period under
`<data>/<namespace>/system/llm-prices/`, or the table `mc_llm_price` on
Postgres, with the config name and the model as columns next to the JSON
document. A period stored before prices named their model still reads: it
prices *any* model of its config (the table says *any model*), behind a price
that names the call's model, and the server logs the first one it reads. Edit
it to give it a model.

Nothing in the open-source runtime charges anything with the prices. The admin
UI prices with them what a session used ([Usage and cost](./agents.md#usage-and-cost))
and each call in a session's traces; cached input is charged at the cached-input
rate where the price has one. In code, `LlmCostService` prices a list of usages
the same way (see [Sessions](../sessions.md#what-a-session-used-and-what-it-cost)). The port, `LlmPriceRepository`, offers
`priceAt(configName, model, instant)` — the period of that config and model
valid on that UTC day — and `LlmPrice.cost(inputTokens, cachedInputTokens,
outputTokens)` does the arithmetic in `BigDecimal`, so a report prices each
call with the rate of its own model and day, and a corrected price applies to
past calls too.

### Writing prices with SQL {#pricing-sql}

A price is one row of `mc_llm_price`; the document in `doc` is the truth and
the columns beside it must agree with it:

```sql
INSERT INTO mc_llm_price (namespace, id, config_name, model, doc)
VALUES ('local', 'price-openai-default-gpt-6-luna-2026', 'openai-default', 'gpt-6-luna',
        '{"id": "price-openai-default-gpt-6-luna-2026",
          "configName": "openai-default",
          "model": "gpt-6-luna",
          "validFrom": "2026-01-01",
          "validTo": null,
          "currency": "USD",
          "inputPerMillion": 0.10,
          "outputPerMillion": 0.50,
          "cachedInputPerMillion": 0.01}'::jsonb);
```

`namespace` is the namespace the config lives in (`local` is the default one).
`validTo` and `cachedInputPerMillion` may be `null` or left out; `currency`
defaults to `USD`. The id is any unique text of lower-case letters, digits, `.`, `_` and `-`,
starting with a letter or digit, at most 128 characters.
Nothing checks overlaps on this path — keep the periods of one config and
model apart yourself.

## Dictating in the chat {#dictation}

The chat composer has a microphone next to the **+**. Press it, speak, press it
again: while it records, the mic turns red and the input's placeholder counts
the seconds; on stop the recording goes to the server, and the transcript lands
in the input — after whatever was already typed, so dictating adds to a draft
rather than replacing it. Nothing is sent on its own; the words are read,
corrected and sent by the person who spoke them.

The chat always asks for the config named **`speech-to-text`**. That is a name,
not a model: point an alias of that name at whichever config should serve the
chat, and swap what is behind it without touching anything else. Without such a
config the mic answers with a toast saying which config to create.

Recording needs a microphone and a **secure context**, which is a browser rule,
not a setting of this application: the microphone is handed out on HTTPS pages
and on `localhost`, and nowhere else. A deployment behind TLS — a reverse proxy
with a certificate, an ingress, Cloud Run — is therefore fine; the same server
reached over plain `http://` on a host name is not, and the placeholder then
says the page is served over plain HTTP. Typing and file upload are unaffected
either way.

Beside the microphone, **Voice conversation** talks with the agent instead:
a hands-free back-and-forth in the open chat, answered aloud through the
`text-to-speech` config. It needs the same secure context; see
[Voice conversations](../voice.md#in-the-chat).

## LM Studio: pick a model instead of typing it {#lm-studio}

A new config starts with no provider selected; the field is required. With
**LM Studio** as the provider the form asks the server at the base URL
what it has installed, and the model field becomes a dropdown:

- the list comes from LM Studio's native REST API (`GET {baseUrl}/api/v0/models`,
  falling back to `/api/v1/models` on newer versions) and is filtered by the
  config's type — chat models (`llm`, `vlm`) for a chat config, embedding
  models for an embedding config. LM Studio serves no transcription models,
  so a speech-to-text config finds none there and points at OpenAI, Groq or a
  local Whisper server instead;
- each entry shows the model's context length and whether it is loaded, e.g.
  `openai/gpt-oss-120b · 32k loaded (max 128k) · tools`;
- picking a model fills in **Context Window Tokens** with the length the model
  is *loaded* with (that is the limit requests hit), or its maximum when it is
  not loaded yet — LM Studio may then load it with a smaller context, so check
  the value after the first call. The **Capabilities** preselection follows
  what LM Studio reports (tool use, vision). Both stay editable;
- a config that has no name yet is named after the picked model — the last
  path segment, so `openai/gpt-oss-120b` becomes `gpt-oss-120b`;
- the base URL defaults to `http://localhost:1234`; changing it reloads the
  list, so a second LM Studio on another machine works the same way;
- a model the config names but the server no longer has stays selectable,
  marked *not installed in LM Studio*;
- there is no API-key field — a local LM Studio takes no key.

When LM Studio is not running (or the URL points elsewhere) the model field
stays a text field and its hint says what went wrong; type the model id as
before, or start LM Studio and re-enter the base URL to load the list.

## Testing a config

Each config's detail view has a **Test** button. It opens a dialog where you
type a test message (for an `Embedding` config the button reads **Embed** and
takes a text to embed), sends a real request to the provider
(`POST /admin/llm-configs/{id}/test`) and shows the outcome:

- ✅ **OK** — credentials and endpoint work; the model replied. The result also
  reports duration, token counts and finish reason.
- ❌ **Error** — shows the failure (bad key, wrong endpoint, model not found,
  provider unreachable…).

A `Speech to text` config is tested with a recording instead of a message: the
dialog shows a drop zone, and dropping or picking an audio file (WebM, WAV,
MP3, M4A, OGG, FLAC) posts it to `POST /admin/llm-configs/{id}/test-audio`.
The transcript comes back in the same dialog, with the detected language and
the length of the recording when the model reports them.

The dialog can also record: **Record** asks the browser for the microphone and
counts the seconds, **Stop** sends what was spoken to the same endpoint. It is
browser-only — the recording is made and posted by the page, the server sees an
ordinary upload. The microphone needs a secure context, so this works on
`localhost` and over HTTPS; elsewhere the status line says the browser refused,
and the drop zone still does the job.

A `Text to speech` config is tested with a text: **Speak** posts it to
`POST /admin/llm-configs/{id}/test-speech`, the audio comes back and plays
in the dialog, and the status line shows how long it took and how much
arrived. A failure comes back as the dialog with the error, like any other
test.

Test a cloud config right after creating it, to confirm the API key and
`baseUrl` before wiring it into an agent.

## API keys via environment variables {#api-keys}

You don't put raw secrets into a config. Instead the `apiKey` (and `model`,
`baseUrl`, `name`) fields support **environment-variable placeholders**:

```json
{
  "name": "claude-default",
  "provider": "ANTHROPIC",
  "model": "${CLAUDE_MODEL:claude-sonnet-4-6}",
  "apiKey": "${ANTHROPIC_API_KEY}"
}
```

How it works:

- **`${VAR}`** is replaced with the value of environment variable `VAR`.
- **`${VAR:default}`** uses `VAR` if set, otherwise the `default` after the
  colon (handy for picking a model id).
- Resolution happens **at use time** (when a gateway makes the call), *not* when
  the config is saved — so the **raw `${...}` placeholder stays in storage** and
  no secret is ever written to disk in the config.
- If you do enter a literal API key, it is stored **encrypted**, not in clear
  text.
- On a server several people share, the `apiKey` is looked up in **your own
  variables** first (profile page → *Your variables*), then the **namespace's**
  (set by its creator), then the process environment — so everyone can bring
  their own key. The other fields skip your own variables: `model` and `baseUrl`
  resolve from the namespace and the process alone. See
  [Environment variables](../environment-variables.md#your-own-and-your-namespaces-variables).
- Of the process environment only the variables the operator allows resolve —
  by default the names the seed configs use, such as `ANTHROPIC_API_KEY`; see
  [which server variables a `${VAR}` may read](../environment-variables.md#which-server-variables-a-var-may-read).
- The model list in the form never resolves a `${VAR}` or an `enc:` value you
  type, and sends a saved key only to the saved base URL: change the base URL
  and enter the key again to list the models there. Saving follows the same
  rule: a config whose base URL changed is saved only with its key entered again.
  The REST API and the LLM gateway app hold to it too: a config sent back with
  the masked key `***` keeps the stored key only for the stored base URL.

So to use Anthropic, you set the config's `apiKey` to `${ANTHROPIC_API_KEY}`
(the bundled `claude-default` already does this) and export the variable before
starting the app:

```bash
export ANTHROPIC_API_KEY=sk-ant-...
```

Local providers (`lm-studio-default`, `gemma-reader`, `embeddings`) need no
key. `agent-default`, which every bundled agent uses, is an alias for
`openai-default` and therefore needs `OPENAI_API_KEY` — or repoint it.

👉 The full list of variables you can set is on the
**[Environment variables](../environment-variables.md)** page.
