- **agents:** **the REST API lists all of a caller's sessions and tells what the task queue does for
  them.** `GET /api/sessions` without `agentId` answers the caller's sessions on every agent.
  `GET /api/tasks`, `GET /api/tasks/{id}` and `POST /api/tasks/{id}/cancel` read and stop the caller's
  turns and tool calls on the queue, and `GET /api/users/me/stream?tasks=true` frames their life
  (`task_submitted`, `task_started`, `task_suspended`, `task_woken`, `task_state_changed`,
  `task_terminal`) beside the session events. What a client needs to show a chat list and a "running"
  badge without the server rendering it.
