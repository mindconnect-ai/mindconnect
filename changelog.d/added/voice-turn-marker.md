- **agents:** **a voice turn is marked as one.** The user message of a turn a voice conversation
  starts carries `inputMode: "voice"` and `spokenLanguage` in its metadata
  (`VoiceTurnMetadata`), so a hook can tell voice turns apart wherever the turn runs.
