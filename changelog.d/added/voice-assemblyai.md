- **llm:** **AssemblyAI as a speech-to-text provider.** A config of the new provider
  `ASSEMBLYAI` transcribes through AssemblyAI's pre-recorded API (module
  `mc-llm-model-assemblyai`), with language and confidence, so the voice
  conversation's discarding of unsure transcripts works with it too. A fresh
  installation is seeded with `assemblyai-speech-to-text` (`ASSEMBLYAI_API_KEY`);
  the voice conversation keeps `speech-to-text` until it is pointed there.
  The model `universal-3-6-pro` goes through AssemblyAI's Sync STT API instead,
  one call per utterance; `assemblyai-voice-speech-to-text` is seeded with it for
  voice conversations.
