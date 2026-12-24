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
- **agents:** **the profile, API tokens and connections over REST.** `GET /api/me` says who the caller is and
  whether they manage the namespace; `/api/me/time-zone` and `/api/me/variables` set their time zone and
  variables. `/api/api-tokens` lists, makes and revokes their API tokens, `/api/connections` their accounts at
  the services their tools work with, with a test and a default. A variable's value, a password and a token's
  secret go in and are never answered again.
- **agents:** **namespaces over REST.** `/api/namespaces` lists the namespaces a caller is in with their role,
  creates one where the installation lets them, selects the one their requests work in when they name none,
  and lets them leave one or, as its creator, delete it with everything in it; `/api/namespaces/{id}/variables`
  sets a namespace's variables for its admins.
- **agents:** **MCP servers over REST.** `/api/mcp-servers` lists, registers, replaces and removes the MCP
  servers of a namespace, probes one before it is stored, lists and refreshes its tools, and searches the
  catalog. The values of a target's `env` and `headers` are answered as `***`; sent back so, they keep the
  stored value.
- **agents:** **The rest of an LLM config over REST.** `/api/llm-configs/{id}/prices` lists, adds, replaces
  and removes its prices; `/api/llm-configs/{id}/models` and `POST /api/llm-configs/models` list the models a
  provider serves, for a stored config or one still being filled in; `…/test-transcription` and
  `…/test-speech` test a speech config with a recording or a message.
- **agents:** **What a session shows beside its messages, over REST.** `/api/sessions/{id}/usage` and
  `/api/agents/{id}/usage` answer tokens and cost, `/api/sessions/{id}/traces` the traced model calls,
  `/api/sessions/{id}/todos` the agent's todo list, and `/api/sessions/{id}/children` the sessions under a
  session.
- **agents:** **A session's own agent, its metadata and new directories over REST.**
  `/api/sessions/{id}/agent` reads and patches the copy of the agent a session runs on (model, instructions,
  tools, sub-agents) without touching the stored agent, `/api/sessions/{id}/metadata` keeps a client's own
  entries such as the chat section, and `POST /api/directories` creates a directory to work in.
- **agents:** **The files of a session over REST.** `/api/sessions/{id}/workspace` lists the directories a
  session works in, downloads a file, replaces its text, deletes a file or folder and downloads a directory as
  a zip, within the session's directories and for who may write to the session.
- **agents:** **Notifications and extensions over REST.** `/api/notifications` lists the caller's open
  notifications with the unread count, marks them read and dismisses them; `/api/extensions` lists the
  extensions as the namespace sees them and switches one on or off for the namespace or its brand.
- **agents:** **Registries over REST.** `/api/registries` manages the repositories a namespace installs from,
  lists what one offers with whether it is installed already, and installs or removes an entry, answering the
  import report item by item.
- **agents:** **Initial data updates over REST.** `/api/initial-data-updates` lists what this version ships
  that the namespace lacks or holds differently and applies an update, one field of it, or all of them.
  Registries, extensions and initial data updates answer only an admin of the namespace.
- **agents:** `GET /api/sessions/{id}/traces` answers what each call cost.
- **agents:** `GET /api/vector-stores/stores/{name}/chunks` pages through the chunks a store's index holds.
- **agents:** `GET /api/files/{id}/usage` says which of the caller's chats and which vector stores use a file.
- **agents:** `/api/user-memories` lists, reads and deletes what agents remember about the users of a namespace,
  for who oversees it; `GET /api/about` answers the build the server runs with its changelog section.
- **agents:** `GET /api/tools` lists the tools that start sub-agents too, in the group `agents`.
- **agents:** `POST /api/sessions/{id}/sub-agents/{agentName}/test` tries an agent as a sub-agent of a chat.
- **agents:** A session the REST API answers names the tool call that started it as a sub-agent's session, `parentToolCallId`.
- **agents:** The session stream of the REST API passes on the events plugins define, as `plugin_event` frames with the plugin's `kind` and `details`; the response reviewers' `review.started` and `review.finished` are the first.
