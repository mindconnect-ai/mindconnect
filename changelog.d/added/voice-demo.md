- **agents:** **a voice demo in plain Java.** `mc-agent-voice-demo` connects a
  microphone and a speaker to `/api/voice` with nothing but the JDK: push to
  talk, the streamed answer printed, each sentence played. The JDK cannot play
  MP3, so set `response_format: wav` on the `text-to-speech` config. The voice
  page gains a section on connecting a microphone from Java and from the browser.
