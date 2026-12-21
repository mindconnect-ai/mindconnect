- **agents:** **the Admin UI runs on Quarkus too.** `agents/platform/quarkus/`
  mirrors the Spring modules: `mc-agent-quarkus-admin-ui-app` serves the same
  screens and the chat on port 9090 from the same framework-free services. A
  first cut for one trusted user: the development user only (no sign-in), file
  stores, no workflow screens, no REST API. The rules both hosts apply moved
  into `mc-agent-host` and `mc-agent-admin-ui-service`; the Spring application
  behaves as before.
