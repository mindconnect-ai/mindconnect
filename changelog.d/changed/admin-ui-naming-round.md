- **Chat UI, Admin UI and REST API: addresses and a key named after what they do.** Chat UI: a message is sent
  with `POST /chat/sessions/{id}/messages` (was `…/chat/stream`), a chat continues on the current agent at
  `…/fork-on-current-agent` (was `…/start-on-current-agent`), the folder dialog lives under `…/directories`
  (was `…/dirs`, `…/dirs-dialog`) and a file is detached with `DELETE …/chat-files?name=` (was `?file=`).
  Admin UI: the initial data screen is `/admin/initial-data-updates` (was `/admin/migrations`), in the menu as
  **Install → Initial data updates**. REST: `PUT /api/sessions/{id}/directories` (was `…/working-dir`); the
  user stream's `session_started` carries `agentId` (was `agentDefinitionId`).
