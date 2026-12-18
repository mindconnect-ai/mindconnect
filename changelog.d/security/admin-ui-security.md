- **agents:** **a member can no longer create a namespace and become its admin.**
  The access policy decides (`MANAGE` on `AccessResource.Namespace.toBeCreated()`):
  only the installation's admins and the `namespace-creator`s of
  `access.namespace-creators` (`MC_NAMESPACE_CREATORS`) may create one, `*` lets
  everybody signed in. This covers the "New namespace" button and the offer of a
  personal namespace.
- **agents:** **a `${VAR}` written in the Admin UI no longer reads any server
  variable.** LLM configs, vector stores and workflows read only the process
  variables in `mindconnect.environment.allowed-variables` (by default the
  names the seed configs use), plus the namespace's and the user's own. The
  config form's model list never resolves a `${VAR}` or an `enc:` value sent
  with the form, and sends a saved key only to the saved base URL; saving a
  config whose base URL changed needs the key entered again — in the REST API and
  the LLM gateway app too, where a config saved with the masked key `***` keeps
  the stored key only for its stored base URL. The standalone LLM gateway app
  reads the same setting.
- **agents:** **an agent's tool can no longer reach the whole host.** On a
  server (`mindconnect.tools.namespace-confined`, on in the `server` profile)
  a tool's `baseDir` and `code_execute`'s `mountDir` must lie inside
  `<data.base-dir>/<namespace>`: the form refuses others, and a stored one is
  ignored with a warning. A call outside a chat, such as the tool test, works in
  `<data.base-dir>/<namespace>/tools` instead of the shared `tools.base-dir`.
- **agents:** **users can no longer give themselves any tool.** On their
  profile they add only tools the namespace's admins allow under **Users may
  add** in the tool's settings; by default only tools that read. The vector
  tools that write (`vector_upsert`, `vector_ingest_file`,
  `vector_delete_file`) are not among them.
