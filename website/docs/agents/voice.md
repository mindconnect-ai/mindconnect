---
title: Voice conversations
---

# Voice conversations

`/api/voice` is a WebSocket for talking with an agent: the client sends what
was said as audio, and gets back the transcript, the agent's answer as it is
written and the answer spoken, sentence by sentence. It is the same agent,
session and memory as a typed chat; only the way in and out is spoken. A turn
is started and streamed the way `POST /api/sessions/{sessionId}/chat` does it,
as the authenticated caller, so the access policy applies to it as to any
other API call.

A server gets the endpoint by depending on `mc-agent-starter-voice`. The module
registers itself, and nothing else is needed. The admin UI app includes it.
The conversation, the protocol and the WebSocket handler live in
`mc-agent-voice-websocket`, which the starter brings; the starter only wires
them.

```xml
<dependency>
    <groupId>ai.mindconnect</groupId>
    <artifactId>mc-agent-starter-voice</artifactId>
</dependency>
```

## What it needs

Two LLM configs, found by name:

- **`speech-to-text`** turns the recording into text. A fresh installation
  is seeded with one (OpenAI's `whisper-1`).
- **`text-to-speech`** speaks the answer. Also seeded: OpenAI's
  `gpt-4o-mini-tts` with the voice `nova`. A config of type `text_to_speech`
  takes `voice`, `response_format`, `instructions` (the speaking style) and
  `speed` as provider parameters.

Both names can be aliases. Point them at other configs to change model or
provider for every caller at once. Without a `text-to-speech` config, the
conversation still works, but answers come as text only. The `ready` frame
says which of the two it is.

### Speech configs per agent {#per-agent}

An agent can name configs of its own, in its metadata under `voice`, beside
the other voice settings kept there
([answering by voice](#answering-by-voice)):

```json
"voice": {
  "speechToText": "assemblyai-voice-speech-to-text",
  "textToSpeech": "tts-calm"
}
```

Both are optional names of LLM configs or aliases. For each, the conversation
takes:

1. the config the agent names, when it exists;
2. otherwise the server's, `mindconnect.voice.speech-to-text` or
   `mindconnect.voice.text-to-speech` (below).

A name whose config was deleted or renamed does not stop the conversation: the
server's config is used, and the server logs a warning naming the agent and
the config each time it looks. Answers are spoken when the config chosen
this way for speaking exists; otherwise they come as text only, as without
the setting. The `Voice conversation open` log line names both configs.

The agent is read from the session, as the session holds it at that moment
(its copy of the agent, as for [answering by voice](#answering-by-voice)). It
is looked up when the conversation opens and again for every turn, so a chat
switched to another agent while the conversation is open transcribes and
speaks as that agent from its next turn on.

The chat's dictation (the microphone in the composer) transcribes with the
`speechToText` of the chat's agent too, else with `speech-to-text`, the
transcription API's default. The transcription API (`/api/transcriptions`)
knows no agent and keeps using the config named in `model`, else
`speech-to-text`.

In the admin UI the agent form has a **Voice** section with both selects
([Agents](./admin-ui/agents.md)). Over REST, `PATCH /api/agents/{id}` is a
JSON Merge Patch, so
`{"definition": {"metadata": {"voice": {"textToSpeech": "tts-calm"}}}}` sets
that one name and keeps every other entry of `voice`, and `null` for a field
removes it. `AgentVoiceSetting` in `mc-agent-plugin-llm` reads and writes the
two fields and the [greeting](#greeting) for Java code; its `writeTo` keeps the
map's other entries.

### Greeting {#greeting}

An agent can open a voice conversation with a fixed text, set in its metadata
under `voice` as `greeting`, beside the two configs:

```json
"voice": {
  "textToSpeech": "tts-calm",
  "greeting": "Hallo, hier ist Ida. Was kann ich für dich tun?"
}
```

In the admin UI it is the **Greeting** field of the agent form's **Voice**
section. Blank or absent means no greeting, the default.

The server says it every time a conversation opens: right after `ready`, for
the session's agent as it is at that moment, with the agent's text-to-speech
config and the `voice` of `start`. It arrives as answers do, a `speech` frame
followed by its audio, so a client plays it unchanged. No model is called and
no turn runs: there is no `token`, `done` or `turn_done`, and nothing is
stored in the session or shown in the chat. The server logs one INFO line
with the session and the greeting's length.

There is no greeting when:

- `start` carries a `message`: the agent opens the conversation with its
  answer to it;
- speech is off (`ready` says `"speech": false`);
- the greeting cannot be spoken: the server logs one warning and sends
  `speech_failed`, and the conversation goes on.

The caller can talk over it as over an answer. `hush` stops it for good (a
`resume` does not bring it back), and so does an utterance, a `text` or a
`cancel`: what is said starts a turn, and the rest of the greeting is not
spoken. Closing the connection while it is spoken stops it quietly.

### Transcribing and speaking with AssemblyAI {#assemblyai}

Speech-to-text and text-to-speech can also go to
[AssemblyAI](https://www.assemblyai.com/docs) (provider `assemblyai`, both
types only). For speaking see [below](#assemblyai-speaking). For transcribing,
the config's model picks AssemblyAI's interface:

| Seeded config | Model | Interface | For |
|---|---|---|---|
| `assemblyai-voice-speech-to-text` | `universal-3-6-pro` | [Sync STT](https://www.assemblyai.com/docs/sync-stt/getting-started/transcribe-a-short-audio-file): one call per utterance | voice conversations |
| `assemblyai-speech-to-text` | `assemblyai-stt-3-7` (or `universal-2`) | pre-recorded: upload, transcript, waiting for it | long recordings |

Both use `${ASSEMBLYAI_API_KEY}`, and the conversation keeps using
`speech-to-text` until you switch it:

1. Set `ASSEMBLYAI_API_KEY` in the server's environment (or put the key into
   the config in the admin UI). For processing in the EU, set
   `ASSEMBLYAI_SYNC_BASE_URL` to `https://sync.eu.assemblyai.com` and
   `ASSEMBLYAI_BASE_URL` to `https://api.eu.assemblyai.com` (or the configs'
   Base URL). A config without a base URL uses AssemblyAI's default host of
   its interface.
2. Set `mindconnect.voice.speech-to-text` to `assemblyai-voice-speech-to-text`,
   which moves the voice conversation only (or name it for one agent,
   [per agent](#per-agent)). To move every caller of
   `speech-to-text` (the chat's dictation and the transcription API too),
   make `speech-to-text` an alias instead: in **LLM Configs** set its
   **Delegates To** to `assemblyai-voice-speech-to-text` (or to
   `assemblyai-speech-to-text` for long files); its OpenAI settings are then
   no longer used.
3. Test the config with a recording in the config's Test dialog first.

With the sync model each utterance is one `POST /v1/transcribe` to
`sync.assemblyai.com`, the audio as it was recorded (WebM, M4A, Ogg/Opus and
others), up to 20 minutes and 30 s of processing. The language of the `start`
frame (or `mindconnect.voice.language`) is sent as `language_codes`
(`de`, `en`, `en_uk`, … 34 codes); without one AssemblyAI steers toward no
language and reports none. Its confidence goes through `min-confidence` like
OpenAI's. With the pre-recorded models each utterance is uploaded, transcribed
and waited for (first look after 250 ms, then up to every 3 s); that path is
built for files and slower per utterance. There the language is sent as
`language_code`, and without one AssemblyAI detects it.

#### Speaking with AssemblyAI {#assemblyai-speaking}

The seeded config `assemblyai-text-to-speech` speaks with
`assemblyai-tts-1-1` (25 languages, German among them; `assemblyai-tts-1`
speaks six). Each sentence is one
[`POST /v1/speech`](https://www.assemblyai.com/docs/tts/api-reference/http-api/create-speech)
to `tts.us.assemblyai.com`, which answers with the whole clip as MP3
(`audio/mpeg`), the format the browser already plays for OpenAI. The installation's
`text-to-speech` stays OpenAI's until you switch it:

1. Set `ASSEMBLYAI_API_KEY` (as above). AssemblyAI's speech has no global
   host; for the EU set `ASSEMBLYAI_TTS_BASE_URL` (or the config's Base URL)
   to `https://tts.eu.assemblyai.com`.
2. Pick the voice in the config's provider parameters: `voice` is an
   AssemblyAI voice id such as `aai-magdalena` (German) or `aai-kyla`
   (English), copied from the voice catalog in AssemblyAI's dashboard;
   `language` is the language's English name (`german`). Without either,
   AssemblyAI speaks English with its default voice; with only `language` it
   takes that language's default voice. `response_format` is `mp3` (default)
   or `wav`. An OpenAI voice such as `nova` is refused by AssemblyAI.
3. Name it for one agent in the agent's **Voice** section (**Text to speech**,
   [per agent](#per-agent)), or for every conversation with
   `mindconnect.voice.text-to-speech: assemblyai-text-to-speech`, or make
   `text-to-speech` an alias of it.
4. Test it in the config's Test dialog first: it speaks the text you enter.

A sentence may have up to 5,000 characters.

## Connecting

The handshake is an ordinary request under `/api`, so it is authenticated the
same way: with authentication on, it needs a bearer token (a personal API
token or a Keycloak access token). It names its namespace with
`X-Mindconnect-Namespace`. Without the header it runs in the default (or
brand) namespace, like any other API call.

```text
GET /api/voice
Authorization: Bearer mct_…
X-Mindconnect-Namespace: family
Upgrade: websocket
```

Browsers cannot set headers on a WebSocket. A web page of another site
therefore talks to its own server, which holds the token and opens this
connection itself. The token then never reaches the browser. The server's own
admin UI has a path of its own for that, below.

## The protocol

Text frames are JSON objects with a `type`; binary frames are audio. What a
turn says carries the type and fields of the
[REST chat stream](./rest-api.md)'s frame for the same thing (`token`,
`done`, `incomplete`); the start takes `agentId` as `POST /api/sessions` does.
As in the REST streams, a frame carries only the fields that are set: one
without a value is left out.

### What the client sends

| Frame | Fields | Meaning |
|---|---|---|
| `start` | `agentId`, `sessionId`, `language`, `inputFormat`, `voice`, `message` | Opens the conversation, once per connection. `agentId` is the agent's id; `sessionId` continues one of the caller's sessions instead. `inputFormat` is the container of the audio to come (`webm`, `wav`, `mp3`, `m4a`, `ogg`). `message` is optional and runs as a first turn right away, e.g. a brief that makes the agent open the conversation. |
| *binary* | the audio | Part of the current utterance. Send pieces while recording, or the whole recording at once. |
| `audio_end` | | The utterance is complete: transcribe it and answer. While the conversation's turn runs, what was heard goes into that turn (`steered`) instead of starting a new one. |
| `text` | `text` | A typed message instead of speech; into the running turn, like an utterance. |
| `hush` | | Stops speaking what the answer has so far, while the turn goes on. Send it when the caller starts talking over the agent. What the agent writes after taking up the next utterance is spoken again. |
| `resume` | | Speaks again after a `hush` that came to nothing (the sound was noise, no utterance follows): what the agent writes from now on is spoken. What the hush dropped stays dropped. |
| `cancel` | | Stops the conversation's turn and its speech and drops audio received since the last `audio_end`. Use it to stop the agent, or when a recording is discarded. |
| `bye` | `reason` (optional) | Ends the conversation; the server closes the connection. `reason` says what ended it and goes into the server log. |
| `client_event` | `event`, `index` (optional), `reason` (optional) | What happened on the client that the server cannot see, for the server log; it changes nothing. `event` is `playback_started`, `playback_ended`, `playback_dropped`, `playback_failed`, `microphone_stopped`, `microphone_resumed`, `page_hidden`, `page_visible` or `utterance_dropped` (a sound too short to send, `reason` saying how long it was voiced); `index` names the `speech` event whose audio it is about; `reason` says why, e.g. `NotAllowedError` for a voice the browser refused to play. Each turn's log line counts what was played, dropped and failed. A `client_event` without `event` is `invalid`. |

### What the server sends

| Frame | Fields | Meaning |
|---|---|---|
| `ready` | `sessionId`, `speech` | The conversation is open. Keep `sessionId` to continue it later; `speech` says whether answers come as audio. |
| `transcript` | `text` | What was heard in the last utterance. |
| `steered` | `messageId`, `text` | The last utterance went into the running turn, as a message typed into it would: no new turn, the answer goes on. Told when the turn takes it up, as the REST chat stream's `steered` frame, with the same `messageId` and `text`. |
| `queued` | `turnId` | The turn stands in line behind another turn of the session — a typed one still running, or one that waits for an answer — and starts once that one has ended. |
| `token` | `text` | A fragment of the answer as it forms. |
| `speech` | `index`, `text`, `mediaType` | One spoken sentence. **The next binary frame is its audio**, a complete file of that type. `index` counts from 1 within a turn; it is no `sequence` of a stream. |
| `done` | `text`, `status`, `incompleteReason`, `roundCap` | The turn came to its end, as the REST chat's `done` frame says it. `text` is the whole answer, the authority over the tokens; `status` how it ended (e.g. `completed`), `incompleteReason` why an incomplete one stopped. Fields without a value are left out. |
| `incomplete` | `turnId`, `interruptions`, `answerByVoice` | The turn waits for an answer — a tool approval, a question to the user — as the REST chat's `incomplete` frame says it. With `answerByVoice` the agent asks the first of them aloud and the next utterance answers it ([answering by voice](#answering-by-voice)); keep listening. |
| `answered` | | The last utterance answered what the turn waited for: the turn goes on, and what it says now is spoken. |
| `turn_done` | | The turn is over; the client may listen again. |
| `error` | `error`, `code` | Something went wrong, in the shape of a REST refusal. `code` is stable and one of the REST API's: `invalid` (a message the server cannot read or does not know, a command before `start`, a second `start`), `too_large` (a text frame or a recording longer than allowed), `not_found`, `forbidden`, `failed` (the turn could not run or failed, or the recording could not be transcribed) — or one of the voice's own: `nothing_heard`, `speech_failed`. After an `invalid` message the connection stays open. |

A turn runs `transcript` (for audio), then tokens and sentences interleaved,
then `done` (or `incomplete`, or an `error` with `failed`) and
`turn_done`. A sentence that cannot be spoken is an `error` with
`speech_failed`; the turn goes on and its answer still arrives in full. Speaking starts with the first finished
sentence, while the agent is still writing. The speech of the next sentences (up to three) is
synthesized while one goes out, and they arrive in order. A sentence ends at `.`, `!`, `?`,
`:` or `;` followed by a space, or at a line break. A full stop after a digit
does not end a sentence, so "am 24. November" is spoken in one piece.

Markdown and control markers are not read aloud. Emphasis, headings, list
bullets, code ticks and link targets are left out of the spoken text, and so
is anything in double square brackets, such as `[[END]]`. A prompt can
therefore ask the agent for a marker meant for the client, for example "write
`[[END]]` after your goodbye". The listener never hears it, and the client
finds it in `done`.

### Example

```text
→ {"type":"start","agentId":"3f0c…","language":"de","inputFormat":"webm",
   "message":"Begin the interview with a short greeting and the first question."}
← {"type":"ready","sessionId":"6e43ad53-…","speech":true}
← {"type":"token","text":"Hallo"} …
← {"type":"speech","index":1,"text":"Hallo, schön, dass du da bist.","mediaType":"audio/mpeg"}
← (binary: mp3)
← {"type":"speech","index":2,"text":"Wie war dein Tag?","mediaType":"audio/mpeg"}
← (binary: mp3)
← {"type":"done","text":"Hallo, schön, dass du da bist. Wie war dein Tag?","status":"completed"}
← {"type":"turn_done"}
→ (binary) (binary) (binary)
→ {"type":"audio_end"}
← {"type":"transcript","text":"Ganz gut, ich war im Park."}
← …
```

## Connect a microphone

### From Java

[`mc-agent-voice-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-voice-demo)
is one file, `VoiceDemo`, with nothing but the JDK: `java.net.http.WebSocket`
for the connection and `javax.sound.sampled` for the microphone and the
speaker. It is push to talk on the console. It prints the transcript and the
tokens, and plays each sentence. Against a server started locally without
Keycloak it needs no token, since every request runs as the dev user. With
authentication on, set `MC_API_TOKEN`.

```bash
java agents/demo/mc-agent-voice-demo/src/main/java/ai/mindconnect/demo/voice/VoiceDemo.java \
     ws://localhost:PORT/api/voice AGENT_ID
```

The lines that matter:

```java
WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
        .header("Authorization", "Bearer " + token)          // only with authentication on
        .buildAsync(URI.create(url), events).join();
socket.sendText("{\"type\":\"start\",\"agentId\":\"" + agentId + "\",\"inputFormat\":\"wav\"}", true);
// record 16 kHz 16-bit mono PCM from a TargetDataLine, put a WAV header in front
socket.sendBinary(ByteBuffer.wrap(wav), true);
socket.sendText("{\"type\":\"audio_end\"}", true);
// in the listener: remember each speech event, play the next binary frame as its audio
```

The JDK cannot play MP3, and MP3 is what a server speaks by default. Set the
provider parameter `response_format` to `wav` on the `text-to-speech` config,
and every `speech` frame comes as `audio/wav`. The browser chat plays WAV too.
Until then the demo saves the sentences as files.

### From the browser

A page does what `voice-conversation.js` in `mc-agent-chat-ui-service` does, which
is the working example:

1. Ask for the microphone with `navigator.mediaDevices.getUserMedia({audio: true})`.
   This needs a secure context.
2. Open the WebSocket with `binaryType = "arraybuffer"`, and send `start` with
   the `inputFormat` the recorder produces (`webm` in Chrome and Firefox, `m4a`
   in Safari).
3. Record an utterance with a `MediaRecorder`, a new one per utterance (only a
   recording's first piece carries the header). When the user stops, by a
   button or a pause that silence detection finds, send the recording as
   binary frames, then `audio_end`.
4. On a `speech` frame, remember `index` and `mediaType`. Make the next binary
   frame a `Blob` of that type, and play the blobs one after another in `index`
   order. On iOS, play them through an `AudioContext` made in the tap that
   opened the conversation; Safari refuses sound that does not start from a gesture.
5. When the user starts talking while it plays, stop playback, drop the
   queue and send `hush`; what the user says then goes into the running turn.
   If it was only noise and no utterance follows, send `resume`.
6. Tell the server what became of the speech with `client_event`
   (`playback_started`, `playback_ended`, `playback_failed` with the error's
   name, …). It changes nothing, but the server log then shows what the caller heard.

Which path the page opens depends on where it comes from. The server's own
pages use `/chat/voice`, which rides the login session (see below). A page
of another site cannot put a bearer token on a WebSocket. Its own server opens
`/api/voice` with the token and relays the frames.

## In the chat {#in-the-chat}

The chat composer of the admin UI has a **Voice conversation** button next to
the microphone (which only dictates into the input). Press it, allow the
microphone, and talk: each pause after speaking ends an utterance, which goes
to the agent as a turn of the open chat. The answer is drawn in the chat as a
typed turn's would be, and spoken sentence by sentence. Talking while the agent
speaks — louder and longer than for a new utterance (`playbackThreshold`,
`bargeInMs` in the page's `TUNING`) — silences it, and what you say goes into its turn, as a message typed into
a running turn does; the turn is not cancelled. While the agent waits for an approval or an answer, the
conversation asks it aloud and keeps listening when the agent [answers by
voice](#answering-by-voice); the card in the chat stays, and whichever answer
comes first counts. Otherwise the conversation stops listening; answer the card
in the chat and it listens again once the turn has gone on. What the agent says
after a card's answer is drawn in the chat but not spoken. Ending the
conversation while the agent waits cancels that turn, as a `bye` does.
Press the button again, or open another chat, to end it. The button shows
what it does (listening, hearing you, speaking, waiting for your answer), and
so does the input's placeholder.

The page cannot send a bearer token, so the server serves the same endpoint a
second time for it, at `mindconnect.voice.browser-path` (`/chat/voice`).
That path sits behind the UI's login session like every other request of the
page, and runs in the namespace the user selected there. Only the page's own
origin may open it: the login cookie travels with any site's handshake, and the
origin check is what keeps another site from talking as the signed-in user.
`mindconnect.voice.allowed-origins` does not apply to it. The button is shown
only on a server that serves this path.

Hands-free listening is tuned in `TUNING` at the top of
`voice-conversation.js` (mc-agent-chat-ui-service): how loud counts as speech,
how long a pause ends an utterance, how long the user must talk to interrupt.
The microphone needs a secure context, as for dictation.

The user message of a voice turn carries `inputMode: "voice"` and
`spokenLanguage` in its metadata (`VoiceTurnMetadata` in
`ai.mindconnect.agent.voice`), kept with the message like any other metadata,
so a hook of the runtime can tell a voice turn wherever it runs;
`VoiceTurnMetadata.isSpoken(metadata)` reads it.

## Limits and behaviour

- **Unsure transcripts are nothing heard.** Speech-to-text models make up
  sentences out of noise ("Untertitel der Amara.org-Community"). Where the
  model says how sure it is, a transcript below
  `mindconnect.voice.min-confidence` (0.3) counts as nothing heard
  (`nothing_heard`): no turn starts, a running turn is not steered and its
  voice goes on, a question asked aloud stays open. The server logs each
  discarded transcript at INFO with its confidence. A Whisper model (OpenAI's
  `whisper-1`, Groq's, a local faster-whisper) is asked for `verbose_json`,
  and the confidence is the mean over its segments of
  `(1 - no_speech_prob) × exp(avg_logprob)`; a `gpt-4o…-transcribe` model is
  asked for its token log probabilities, and the confidence is `exp` of their
  mean. AssemblyAI gives a `confidence` from 0 to 1 with every transcript,
  which is taken as it is. A speech-to-text config that sets its own
  `response_format`, or another model, gives no confidence, and every
  transcript counts.
- **One turn at a time.** A new utterance or text while the conversation's
  turn runs goes into that turn, as the typed chat steers one. The words the
  agent wrote between `hush` and taking up the utterance are not spoken. An
  utterance in which nothing is heard, or a `resume` after noise, lets the
  voice go on from the text that comes next; what the hush dropped stays
  dropped. While a typed turn of
  the session runs, an utterance is a turn of its own and waits (`queued`).
- **A greeting is not a turn.** An agent's [greeting](#greeting) comes as
  `speech` frames without a turn around them; `hush`, an utterance or a
  `text` stop it.
- **The turn ends with the conversation.** A disconnect, `bye` or `cancel`
  cancels the conversation's turn. That differs from the REST chat, where a
  turn runs on when the client goes away. Only the voice turn is cancelled:
  a typed turn of the same session is left alone.
- **Approvals by voice only where the agent says so.** Without
  [answering by voice](#answering-by-voice), a turn that waits for an
  approval or a question ends with `incomplete`, and the next utterance,
  text or `cancel` cancels it, unless it was answered elsewhere, such as in
  the typed chat, and runs on there.
- **Utterance size.** One utterance may carry up to
  `mindconnect.voice.max-utterance-bytes` (10 MiB by default). A recording
  that grows past it gets `too_large` once; the rest of it is
  dropped until `audio_end` or `cancel`. Audio may come in frames of any
  size; a text frame (a command) may carry up to 65,536 characters.
- **Sessions are the caller's.** `sessionId` must be a session the
  authenticated user may write in, as the access policy decides: by default
  their own. One they may not see is `not_found`, one they may see but not
  write in `forbidden`, as the REST API answers them. An agent the policy
  does not let them use is `forbidden` too. The connection stays open.

## Answering by voice {#answering-by-voice}

An agent can let the voice conversation ask what its turn waits for aloud and
take the next utterance as the answer. It is off unless the agent's metadata
says so, under `voice.answerQuestionByVoice`:

```json
"voice": {
  "answerQuestionByVoice": {
    "enabled": true,
    "approvalQuestion": "Darf ich {tool} ausführen? Ja oder nein?",
    "yesWords": ["ja", "okay", "mach das"],
    "noWords": ["nein", "stopp", "lass das"],
    "notUnderstood": "Das habe ich nicht verstanden. Ja oder nein?"
  }
}
```

Only `enabled` is needed; what is left out is the built-in default (the
sentences above, yes and no words in German and English). The setting is read
from the agent as the session took it.

- **What is asked.** A tool approval is asked with `approvalQuestion`,
  `{tool}` replaced by the tool's name spoken as words (`delete_file` as
  "delete file"); a question to the user is asked as the agent wrote it.
  Other kinds — a hand-off to a colleague, a login — are not asked aloud:
  while one of them is open, the conversation behaves as without the
  setting.
- **How an approval is decided.** By fixed words, no model. What was said is
  lowercased, every character that is not a letter or digit becomes a space.
  It is a **yes** when it starts with a yes word, contains no no word and has
  at most 6 words; a **no** when it starts with a no word and has at most 6
  words; anything else is not understood. A yes approves the call once
  ("always allow" is not offered by voice), a no refuses it with what was
  said as the note. Not understood, the agent says `notUnderstood` and keeps
  waiting. A transcript the speech-to-text model made up out of noise does not
  start with a yes word, so it never approves.
- **A question to the user** is answered by whatever was said.
- **Nothing heard** (`nothing_heard`) changes nothing: the question stays open.
- **What follows is spoken.** Once answered (`answered`), the conversation
  follows the turn as it goes on and speaks it. When it asks again, the next
  question is asked the same way, one after another; a sub-agent's questions
  too, since the answer goes to whatever turn waits for it.
- **Answered elsewhere.** The card in the chat stays. When it was answered
  there first, an utterance meant as the answer reaches nothing and is taken
  as a turn of its own instead.
- `cancel` and `bye` still cancel the waiting turn.

## Settings

| Property | Default | |
|---|---|---|
| `mindconnect.voice.enabled` | `true` | Registers the endpoint |
| `mindconnect.voice.path` | `/api/voice` | Where it is served |
| `mindconnect.voice.browser-path` | `/chat/voice` | Where the server's own pages open it, with the login session; empty switches it and the chat's button off |
| `mindconnect.voice.speech-to-text` | `speech-to-text` | LLM config (or alias) that transcribes, for an agent that names none of its own ([per agent](#per-agent)) |
| `mindconnect.voice.text-to-speech` | `text-to-speech` | LLM config (or alias) that speaks, for an agent that names none of its own |
| `mindconnect.voice.language` | `de` | Spoken language when `start` names none |
| `mindconnect.voice.max-utterance-bytes` | `10485760` | Largest utterance |
| `mindconnect.voice.min-confidence` | `0.3` | How sure the transcription must be (0 to 1) for an utterance to count; raise it when noise still gets through, lower it when short answers are lost. `0` takes every transcript |
| `mindconnect.voice.allowed-origins` | *(none)* | Origin patterns allowed to connect to `path` from a browser. Empty means same-origin only; server-side clients send no origin and are always let through. `browser-path` is always same-origin only. |

## In code

Spoken output is a gateway of its own, next to chat and transcription:
`LlmSpeechGateway` in `mc-llm-gateway-api` speaks a text with a config named
by its name, aliases followed ([LLM gateway](./llm-gateway.md)).
`OpenAiSpeechModel` in `mc-llm-model-standard` calls the OpenAI-compatible
endpoint `POST /v1/audio/speech`. A library that wants speech without the
WebSocket uses the gateway directly.
