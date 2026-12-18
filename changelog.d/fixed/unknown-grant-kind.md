- **agents:** A server reads a namespace whose grants include a kind or action it does not know, such as one a
  newer version saved, instead of failing to start. It ignores such a grant, logs it once and keeps it unchanged
  on every save, so rolling back and forward again loses nothing.
