- **agents:** **the Admin UI runs on Quarkus too.** `agents/platform/quarkus/`
  mirrors the Spring modules: `mc-agent-quarkus-admin-ui-app` serves the same
  screens, the chat and the workflow screens on port 9090 from the same
  framework-free services. A first cut for one trusted user: the development
  user only (no sign-in), stores on files or in Postgres, no REST API. The rules both hosts apply
  moved into `mc-agent-host`, `mc-agent-workflow-host` and
  `mc-agent-admin-ui-service`; the workflow screens are now
  `mc-workflow-admin-ui-service` on `mc-workflow-admin-service`, without Spring.
  The Spring application behaves as before; `mc-agent-api-app` no longer
  answers `/workflow-admin`.
