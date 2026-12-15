- **agents:** **spoken conversations with an agent over a WebSocket.** The new
  module `mc-agent-starter-voice` adds `/api/voice` to a server that depends on it
  (the admin UI app does): audio in, the transcript, the agent's answer as
  tokens and spoken back sentence by sentence, in the frames of the REST chat
  stream (`token`, `done`, `incomplete`). The handshake is authenticated like
  any `/api` call and the turn runs as the caller, under the access policy;
  unlike a REST turn, the voice turn is cancelled when the client hangs up.
  Spoken output comes from the new LLM config type `TEXT_TO_SPEECH`
  through `LlmSpeechGateway` (OpenAI-compatible `/v1/audio/speech`), seeded as
  `text-to-speech`; its Model dropdown lists the provider's speech models and
  its Test button in the admin UI speaks a text. The chat composer gets a
  **Voice conversation** button: a hands-free spoken back-and-forth in the
  open chat, over the same endpoint at `/chat/voice` (`mindconnect.voice.browser-path`) with the login
  session, same-origin only. See
  [Voice conversations](https://mindconnect-ai.github.io/mindconnect/agents/voice).
