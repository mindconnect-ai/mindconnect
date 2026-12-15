- **agents:** **the runtime checks who may reach a stored file.** The access
  plugin decorates the file store: a user finds and reads their own files and
  those stored for nobody, lists and deletes only their own; the system
  reaches all. Every client gets this, not only the REST API.
- **agents:** **a user's own memory comes from the runtime:**
  `OwnMemoryService` reads and deletes the scope's user's entries only; the
  REST memory endpoints use it.
- **agents:** **transcription jobs belong to the runtime:**
  `TranscriptionService` (`mc-agent-plugin-llm`, installed by the starter)
  queues and finds them; the access plugin checks the config's use and that
  only the requester and the system read a job. `AgentVoiceSetting` moved
  there too.
- **agents:** **session attachments belong to the runtime:**
  `SessionAttachmentService` (`mc-agent-management`, offered by
  `SessionAttachmentPlugin` on the file store) attaches, detaches and lists a session's files and cleans up after a
  deleted session; the access plugin asks write rights to attach or detach,
  read rights to list. REST, chat and the Responses API call it.
- **agents:** **a session's files are readable by its readers:** a file a
  session refers to (attachment or message part) is read through
  `SessionAttachmentService.findFile`/`getContent` by whoever may read the
  session; the chat UI and the model's media reader use it. `MediaReader.read`
  now names the session. The file store itself still hands out own files only.
- **agents:** **agent editing belongs to the runtime:** `AgentEditingService`
  (`mc-agent-management`, `AgentEditingPlugin`) keeps the rules of an edited
  agent (validation, tool bindings, path confinement) over the checked agent
  management; REST and the admin UI use it.
- **agents:** **skill editing belongs to the runtime:** `SkillEditingService`
  (`mc-agent-management`, `SkillEditingPlugin`) lists stored skills and the
  caller's own `SKILL.md` files over the checked skill store; changing a file
  is refused as `READ_ONLY`. REST and the admin UI use it.
- **agents:** **access editing is the runtime's `AccessManagement`:** the
  api-service's `AccessEditingService` repeated it and is gone; REST maps
  groups and grants in `AccessApiService`, the admin UI keeps groups and
  grants through `accessManagement()` directly.
- **llm:** **testing an LLM config belongs to the gateway:** `LlmConfigTestService`
  (`mc-llm-gateway`, provided by `LlmGatewayPlugin`) runs the chat, embedding,
  transcription and speech tests; the access plugin asks `USE` on the config.
  REST and the admin UI get it from the runtime.
- **vector stores:** **index passwords and ingestion belong to the runtime:**
  `VectorStoreEditingService` (`mc-agent-management`, `VectorStoreEditingPlugin`)
  masks index passwords, ingests stored files and uploads (workflow or direct)
  and removes members over the checked store service and file store.
- **credentials:** **connection setup belongs to the runtime:** `ConnectionService`
  gains the installed tools' specs and testers, `test` (renew, test, record)
  and `updateSetupNotices`; `UserToolCatalogue` (`mc-agent-tool`, from the user
  plugin) offers what users may add. The api-service keeps only the OAuth arrival.
- **access:** **the UIs ask the runtime:** `CallerAccess` and `SessionAccess`
  are gone; the admin UI's session dialogs, task board and memories, the chat
  page and voice ask `runtime.accessGuard()` and open sessions through the
  checked session management.
- **admin UI:** **the UIs no longer use the api-service:** they read who acts
  from the thread's scope and the vector stores from the runtime;
  `AccessResource.ofKind` names a definition by its REST kind for both.
- **REST, UI, voice:** the caller is the user of the request's scope; `CurrentCaller` and
  `CurrentUserResolver` are gone. Status codes and error bodies unchanged.
- **REST, admin UI:** session events have one JSON type, `ManagedSessionEvent`; keys unchanged.
- **vector stores:** the ingestion workflow runs from `IngestionWorkflowPlugin` (`mc-agent-management-workflow`).
- **access:** the users' connections are checked (`AccessCheckedConnectionService`); opening a session or
  changing its agent through `SessionService` asks `USE` on the agent.
- **agents:** `ManagementRuntime.scope()` says who the runtime acts for; clients that only read it use it.
- **access:** a namespace's tool settings go through `ToolSettingsService`: users read, managers and the system change.
- **workflow:** new module `mc-agent-management-workflow` holds the workflow plugins and step invokers without Spring.
- **spring:** `PostgresTaskQueue` is gone: `mc-agent-starter-postgres` contributes the task queue in the database as a `Plugin` bean where `mindconnect.task-queue.persistence=postgres`.
