- **agents:** the services behind the REST API and the Admin UI (`SessionFileService`, `CurrentCaller`, `SessionAccess`, …)
  moved without Spring to `mc-agent-api-service`, package `ai.mindconnect.agent.api.service`; `VectorStoreRestService` is
  `VectorStoreManagementService`. URLs and answers unchanged.
