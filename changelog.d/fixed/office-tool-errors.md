- **tools:** **a refused or failed mail or calendar tool call is reported as
  failed.** Office tools answered every error as a success with an "Error: …"
  text; the model saw the same text, but the call was not marked failed for
  the chat, the journal and the plugins that look at it. They now return a
  failed output with that text.
