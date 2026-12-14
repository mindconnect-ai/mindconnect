- **agents:** the services behind the REST API (`CurrentCaller`, `SessionAccess`, …) moved without Spring to
  `mc-agent-api-service`, package `ai.mindconnect.agent.api.service` with a sub-package per topic (`session`, `vectorstore`, `agent`, …): one `<X>ApiService` per `<X>ApiController`
  (`SessionApiService`, `SessionFileApiService`, `AgentApiService`, `TranscriptionApiService`, …), using the
  `ManagementRuntime` as any client would, its public methods only the endpoints; work the REST API and the UIs
  share is a `<Thing><Job>Service` (`AgentEditingService`, `SessionAttachmentService`, …) the UIs call directly.
  The Admin UI's own services moved to `mc-agent-admin-ui-service`.
  `FilesApiController` is `FileApiController`, `SessionFilesApiController` `SessionFileApiController`. URLs and
  answers unchanged.
