- **voice:** **talking over the agent no longer cancels its turn.** It silences the voice, and
  what the user says goes into the running turn, as a message typed into it does; only the
  conversation's cancel or its end stops the turn. Protocol: new client frame `hush`, new
  server frame `steered`.
