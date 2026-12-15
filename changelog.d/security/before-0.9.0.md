- **agents:** **MCP `env` and `headers` are stored encrypted on a host of
  starters alone.** The MCP starter looked for a `SecretCipher` bean, which only
  the bundled apps define, so with `mindconnect.encryption.secret-key` set the
  tokens of MCP registrations were still written in plain. It now takes the
  runtime's key; values written in plain are encrypted at the next start.
- **agents:** **`mail_attachment_fetch` asks for approval.** It writes an
  attachment into the working directory and replaces a file of the same name,
  but ran unasked; it now asks like the other tools that write a file.
- **agents:** **a thread no longer inherits the scope bound on the thread that
  started it.** A pool thread made during a request kept that request's
  namespace and user for good, for whatever it ran later without a binding of
  its own. Work handed to another thread is handed its scope
  (`ThreadBoundScopeSupplier.wrap`, or `runIn` with the scope read before);
  the chat's connection check now is.
  The tool warm-up hands its threads the scope the start binds (on a strict
  host the system of `mindconnect.namespace`); a warm-up started outside any
  scope on a strict host picks no namespace.
