- **voice:** **noise no longer becomes words.** A transcript the speech-to-text model is unsure of
  (below `mindconnect.voice.min-confidence`, 0.3) counts as nothing heard; Whisper and the gpt-4o
  transcribe models report the confidence (`LlmTranscriptionResult.confidence`). Talking over the
  agent needs more voice for longer than before.
