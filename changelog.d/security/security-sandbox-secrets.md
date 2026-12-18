- **agents:** **MCP server secrets are stored encrypted.** The values of a
  registration's `env` and `headers` (API keys, bearer tokens) were stored in
  plain text in the file or Postgres store. With an encryption key
  (`MINDCONNECT_ENCRYPTION_SECRET_KEY`) they are now stored as `enc:` values
  like a connection's credentials; registrations written before are read as
  they are and stored encrypted at the next start. `${VAR}` placeholders and
  the names stay readable, and without a key nothing changes. A docker MCP
  server now gets its variables as `-e NAME` with the value in the CLI's
  environment, so they no longer show in the process list.
- **workflow:** **a `${…}` placeholder reads data only.** A path such as
  `${x.class.classLoader}` reached the Java class of a variable, and a path
  segment could call any public method without arguments. A segment now reads
  only a getter or a record-style accessor; `class`, `hashCode`, `toString`,
  methods returning nothing and static methods read as an unknown property.
