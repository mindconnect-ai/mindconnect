- **agents:** **spoken conversations with an agent over a WebSocket.** The new
  module `mc-agent-starter-voice` adds `/api/voice` to a server that depends on it
  (the admin UI app does): audio in, the transcript, the agent's answer as
  tokens and spoken back sentence by sentence. The handshake is authenticated
  like any `/api` call and the turn runs as the caller, under the access
  policy. Spoken output comes from the new LLM config type `TEXT_TO_SPEECH`
  through `LlmSpeechGateway` (OpenAI-compatible `/v1/audio/speech`), seeded as
  `text-to-speech`; its Model dropdown lists the provider's speech models and
  its Test button in the admin UI speaks a text. See
  [Voice conversations](https://mindconnect-ai.github.io/mindconnect/agents/voice).
