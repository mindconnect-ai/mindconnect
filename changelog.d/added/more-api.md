- **agents:** **the REST API lists all of a caller's sessions and tells what the task queue does for
  them.** `GET /api/sessions` without `agentId` answers the caller's sessions on every agent.
  `GET /api/tasks`, `GET /api/tasks/{id}` and `POST /api/tasks/{id}/cancel` read and stop the caller's
  turns and tool calls on the queue, and `GET /api/users/me/stream?tasks=true` frames their life
  (`task_submitted`, `task_started`, `task_suspended`, `task_woken`, `task_state_changed`,
  `task_terminal`) beside the session events. What a client needs to show a chat list and a "running"
  badge without the server rendering it.
- **agents:** **the tool catalog and a user's own tools over REST.** `GET /api/tools` lists every tool the
  runtime can provide; `/api/tools/{name}/settings` reads, replaces and resets what the namespace changed about
  one, and `POST /api/tools/{name}/test` runs it once — both for the namespace's managers. `/api/user-tools`
  lists, adds, replaces and removes the tools a caller added to their own chats, `/api/user-tools/offers` what
  they may add.
