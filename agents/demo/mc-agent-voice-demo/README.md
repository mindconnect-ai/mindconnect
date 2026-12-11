# mc-agent-voice-demo

**Client developer:** A Java developer who wants to talk with an agent of a running server: a
microphone and a speaker on its [voice WebSocket](../../../website/docs/agents/voice.md), with
nothing but the JDK.

## What it shows

[`VoiceDemo`](src/main/java/ai/mindconnect/demo/voice/VoiceDemo.java) is one file. It connects with
`java.net.http.WebSocket`, records with `javax.sound.sampled` and plays the answer back the same
way. Push to talk on the console: Enter starts recording, Enter again sends it.

```java
WebSocket socket = builder.buildAsync(URI.create(url), events).join();
send(socket, Json.command("start", "agentId", agentId, "inputFormat", "wav"));
// Enter … Enter
sendAudio(socket, Wav.of(microphone.stop(), MICROPHONE));   // binary frames
send(socket, Json.command("audio_end"));
```

```
Connected, session 6e43ad53-…
[Enter] talk   [text + Enter] write   [/bye] end

(recording, Enter to send)

you: Wie spät ist es in Canberra?
agent: In Canberra ist es gerade 9:41 Uhr.
[Enter] talk   [text + Enter] write   [/bye] end
```

- The microphone records 16 kHz, 16-bit mono PCM. The demo sends it as a WAV file
  (`inputFormat: wav`), in 32 KiB binary frames, and then `audio_end`.
- Each `speech` event announces one sentence. The binary frame after it is that sentence's audio.
  The demo plays the sentences in order on a thread of its own, so tokens keep printing while it
  speaks.
- Pressing Enter while the agent speaks stops playback and sends `cancel` (barge-in).
- A typed line goes as `text`. `/bye` sends `bye`, and the server closes the connection.

## Speech the JDK can play

The JDK plays WAV and raw PCM, not MP3. A server speaks MP3 unless its `text-to-speech` LLM config
says otherwise. Set the provider parameter `response_format` to `wav` on that config (Admin UI,
*LLM configs*). The browser chat plays WAV too, so nothing else changes. Until then, the demo saves
each sentence as an `.mp3` file in a temporary directory and prints where.

## Run

Start a server that has the voice endpoint, such as the Admin UI app. Find the id of an agent
(`GET /api/agents`), then run the file with `java`. Nothing needs to be built:

```bash
java agents/demo/mc-agent-voice-demo/src/main/java/ai/mindconnect/demo/voice/VoiceDemo.java \
     ws://localhost:PORT/api/voice AGENT_ID
```

| Setting | Argument | Environment |
|---|---|---|
| The endpoint | 1st | `MC_VOICE_URL` |
| The agent's id | 2nd | `MC_AGENT_ID` |
| A bearer token: a personal API token or a Keycloak access token | | `MC_API_TOKEN` |
| The namespace (`X-Mindconnect-Namespace`) | | `MC_NAMESPACE` |
| The spoken language, e.g. `en` | | `MC_VOICE_LANGUAGE` |

A server started locally without Keycloak (`mindconnect.auth.enabled=false`) takes every request as
its dev user, so no token is needed. With authentication on, put a personal API token into
`MC_API_TOKEN`. The demo puts it on the handshake and never prints it.

On macOS, the terminal needs permission to use the microphone (System Settings, *Privacy &
Security*, *Microphone*).
