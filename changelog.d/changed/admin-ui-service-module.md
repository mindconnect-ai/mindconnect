- **admin UI:** **the admin UI's Spring-free code lives in `mc-agent-admin-ui-service`**, what the admin and the
  chat UI share in `mc-agent-ui-shared` (package `ai.mindconnect.agent.ui.shared`, e.g. `FormBody`,
  `UiComponent`, `SessionOwnership`); `mc-agent-admin-ui-rest` keeps the Spring configurations, controllers,
  filters and assets. `HostNamespaces` moved to `mc-namespace-api`, `ParamFormFields` to `mc-workflow-step-form`.
  The admin services are `@Bean`s of configurations now, no longer scanned components; packages unchanged.
- **admin UI:** the screen classes are grouped by area (`ai.mindconnect.agent.admin.ui.shell`, `.common`, `.agent`, `.llm`, `.session`, …) instead of by layer, and types have singular names with role suffixes (`HostNamespaces` → `HostNamespaceResolver`, `ChatConnections` → `ChatConnectionSource`, `ChatHostLinks` → `ChatHost`, `*View` → `*Page`); `AdminMenuContribution` lives in `ui.shell`.
- **admin UI:** pages build their own content and return the whole `UiPage` (also in the MCP gateway and registry modules); `AdminPage` is gone; `DialogPatch` in `mc-agent-ui-shared` opens dialogs, and Close/Cancel remove them in the browser — the `…/dialog/close` endpoints are gone.
