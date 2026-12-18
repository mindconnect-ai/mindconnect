- **agents:** the services behind the REST API moved, without Spring, to `mc-agent-api-service`
  (`ai.mindconnect.agent.api.service`, was `ai.mindconnect.agentrest.service`): one `<X>ApiService` per
  `<X>ApiController`. `FilesApiController` is `FileApiController`, `SessionFilesApiController`
  `SessionFileApiController`. URLs and answers unchanged.
