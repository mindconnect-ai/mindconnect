- **agents:** **the bundled `coding-assistant` asks for up to 32,000 output tokens.** It ran on the LLM
  config's limit (4,096 for the bundled OpenAI config), which a model that thinks and writes a file
  in one call exceeds, so turns ended without an answer. A namespace seeded before keeps its stored
  agent; the CLI offers the update at its next start.
