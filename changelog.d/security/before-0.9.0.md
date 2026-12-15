- **agents:** **MCP `env` and `headers` are stored encrypted on a host of
  starters alone.** The MCP starter looked for a `SecretCipher` bean, which only
  the bundled apps define, so with `mindconnect.encryption.secret-key` set the
  tokens of MCP registrations were still written in plain. It now takes the
  runtime's key; values written in plain are encrypted at the next start.
