- **agents:** **the runtime keeps the rules the REST API and the UIs kept**, so every client gets them, and the
  access plugin checks them: a session's attachments (`SessionAttachmentService`), a user's own memory
  (`OwnMemoryService`), editing agents, skills and vector stores (`AgentEditingService`, `SkillEditingService`,
  `VectorStoreEditingService`), a namespace's tool settings (`ToolSettingsService`), connection tests
  (`ConnectionService.test`). `TranscriptionJobService` is `TranscriptionService` (`mc-agent-plugin-llm`),
  `LlmConfigTestService` is in `mc-llm-gateway`; `SessionAccess` is gone.
- **agents:** **a stored file is reached by its user:** a user finds and reads their own files and those stored
  for nobody, lists and deletes only their own; a file a session refers to is read by whoever may read the session.
