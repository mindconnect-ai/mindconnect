- **agents:** **what the model says before it calls a tool is kept.** An answer that had text
  and tool calls at once lost the text: it streamed, but the stored message held only the calls,
  so a reload of the chat and the next model call never saw it. The message that calls the tools
  now keeps the text, the chat draws it above the tool cards, and it is sent back to the model with
  the calls (Anthropic, Gemini and Chat Completions as a text part before the calls).
