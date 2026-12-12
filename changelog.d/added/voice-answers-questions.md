- **voice:** **a voice conversation can answer approvals and questions.** With
  `voice.answerQuestionByVoice.enabled` in an agent's metadata, a turn that waits for a tool
  approval or a question to the user asks it aloud, takes the next utterance as the answer
  (yes and no by fixed words, no model) and speaks how the turn goes on. Off by default.
  Protocol: new server frame `answered`; `incomplete` carries `answerByVoice`.
