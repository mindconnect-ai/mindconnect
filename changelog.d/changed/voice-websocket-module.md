- **agents:** **the voice endpoint's logic is a module of its own.** The
  conversation, protocol and WebSocket handler moved to
  `mc-agent-voice-websocket`; `mc-agent-starter-voice` only registers them and
  stays the one dependency a server adds. The auto-configuration's package is
  now `ai.mindconnect.agent.starter.voice`.
