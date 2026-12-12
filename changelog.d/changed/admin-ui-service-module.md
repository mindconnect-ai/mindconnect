- **admin UI:** **the admin UI's Spring-free code lives in `mc-agent-admin-ui-service`**, what the admin and the
  chat UI share in `mc-agent-ui-shared` (package `ai.mindconnect.agent.ui.shared`, e.g. `FormBody`,
  `UiComponent`, `SessionOwnership`); `mc-agent-admin-ui-rest` keeps the Spring configurations, controllers,
  filters and assets. `HostNamespaces` moved to `mc-namespace-api`, `ParamFormFields` to `mc-workflow-step-form`.
  The admin services are `@Bean`s of configurations now, no longer scanned components; packages unchanged.
