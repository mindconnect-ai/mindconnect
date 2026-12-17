- **agents:** **the REST API answers every list as `{data, hasMore}`** instead of a bare array —
  sessions, messages, interruptions, waiting messages, a session's files, agents, skills, LLM configs and
  providers, memories, files, vector-store templates, stores, indexes, entries and search hits, groups and
  grants. `hasMore` is `false` everywhere until an endpoint pages.
- **agents:** **REST resources are named like the Java verbs.** `GET /api/sessions/{id}/history` is
  `GET /api/sessions/{id}/messages`; `POST /api/sessions/{id}/chat` takes only the JSON body
  `{message, parts?}` (the plain-text body is gone), `POST /api/sessions/{id}/steer` takes `{message}` the same way; `POST /api/llm-configs` creates a config (id and version
  are the store's) and `PATCH /api/llm-configs/{id}` changes one by merge patch, as for agents and skills —
  both answer the config as stored, with its version.
- **agents:** **every REST refusal is `{error, code}`** (plus `expectedVersion`, `storedVersion` for a `stale_version`) with a stable `code`
  — no more `{"error": …}` of a single controller, plain-text or empty error bodies. New codes:
  `unauthorized` (401), `too_large` (413), `not_configured` (503: vector stores, memory, attachments — the
  memory endpoints answered 404), `failed` (500: a failed attach, which answered 200 with `status: "failed"`).
  An unknown vector-store template or index, and a file one may not read attached by id, answer 404. With sign-in
  on, the 401/403 of the sign-in itself is `{error, code}` too (was `{status, error, message}`).
- **agents:** **SSE keys follow the Java names, enum values are lower snake case on the wire:** `done` and
  `interruption_resolved` carry `status` (was `verdict`), `done` `incompleteReason` (was `reason`), tool frames
  `durationMillis` (was `durationMs`), the session stream `sequence`, `firstBufferedSequence`, `latestSequence`
  (were `seq`, `firstBufferedSeq`, `latestSeq`); `?afterSeq=` is `?lastSequence=`, `?fromSeq=&toSeq=` is
  `?fromSequence=&toSequence=`. Every enum the REST API writes — statuses, `code`, `kind`, `source`, `indexing` … —
  is `needs_approval`, not `NEEDS_APPROVAL`, and is read in that spelling alone (any other answers 400 `invalid`
  naming the values there are); stored data keeps its form, and so does every other JSON body of the host — the spelling is the REST starter's controllers' alone. A message's `type` (`user`, `assistant`, `tool_call`,
  `tool_dispatched`, `tool_result`, `interruption`) and an image part's `detail` are lower case on the wire too;
  the session files keep theirs. A standard LLM provider is `openai` in a config and in the provider list (stored
  configs keep `OPENAI`). The voice WebSocket speaks the same: lower-case `code` (`nothing_heard`), no null fields. The Responses API reports the round cap as `max_rounds`, not
  `max_tool_calls`.
- **agents:** **SSE frames leave out the fields their type does not use** (no more `"callId": null` …) on the
  session, chat, user and transcription streams; a missing field reads as none.
- **agents:** **`sub_agent_done` comes for every end of a sub-agent**, with `status` (`completed`, `incomplete`,
  `cancelled`, `failed`) and, for a failed one, `error` — a sub-agent that broke off was told of by nothing but
  its caller's tool call. 0.8.4's `sub_agent_error` is not coming back.
- **agents:** **new REST endpoints for what the Java API already does:** `PATCH /api/sessions/{id}`
  (`{title}` renames, `{agentId}` runs the session on that stored agent), `POST /api/sessions/{id}/fork`,
  `GET /api/access/members` and `PUT /api/access/members/{email}` (`{role}`), checked as their neighbours.
- **agents:** **cancelling a turn is `POST /api/sessions/{id}/cancel`** (was `DELETE /api/sessions/{id}/chat`).
- **agents:** **both SSE streams of a session carry every frame as `{sequence, turnId, event}`**, the chat
  stream of `POST …/chat` too, numbered like the session stream, so a client whose chat broke off goes on with
  `GET …/stream?lastSequence=`. The `attached` and `incomplete` frames are wrapped too, without `sequence`;
  `run`, `liveRun` and `depth` are gone. `steered` carries `messageId` (was the message's id in `taskId`), and an
  `error` frame is `{type: "error", error, code: "failed"}` (was `text`).
- **agents:** **an approval for the session is `remember: "session"`** (was `remember: true`), in the Responses API's `interruption_response` too, also where an
  answered question's message reads its answer back; stored answers keep `true`. Every interruption carries its
  `id` (the waiting call's id, which an answer names). The `interruption_requested` frame's `call` carries the
  call's `arguments`, as the interruptions list does (was `{}`).
- **agents:** **REST request bodies are read strictly:** a key an endpoint does not take answers `400 invalid`
  naming it (a `userId` in `POST /api/sessions` was ignored); a body that cannot be read no longer echoes the
  JSON library's message.
- **agents:** **one error shape everywhere:** the voice socket's `error` is `{type, error, code}` (was `message`)
  with the REST codes — `bad_message`, `bad_request`, `not_started`, `already_started` are `invalid`,
  `message_too_long` and `utterance_too_long` `too_large`, `turn_failed` `failed`; `nothing_heard` and
  `speech_failed` stay. `POST /api/llm-configs/{id}/test` answers `error` and `durationMillis` (were
  `errorMessage`, `durationMs`). Under `/api` every refusal is `{error, code}`, also an unknown address, a
  method or media type an endpoint does not take, and a server failure (`500 failed`, its cause only in the
  log). Under `/v1` a refused sign-in is OpenAI's `{error: {type, message}}`.
- **agents:** **voice socket names:** `speech` carries `index` and `mediaType` (were `sequence`, `contentType`),
  `client_event` `index`, `bye` `reason` (was `why`); `steered` carries `messageId` and `text` and comes when
  the turn takes the utterance up.
- **agents:** **a file has one spelling:** `id` (or `fileId` where referenced), `name`, `mediaType`, `sizeBytes`,
  `createdAt`, `userId` — `/api/files` answered the store's `contentType`, `size`, `creator`. A session's files
  are `/api/sessions/{id}/attachments` (was `…/files`), detached with `DELETE …/attachments/{name}` (was
  `…/files?name=`); attaching answers `{file, store, message}` without the constant `status`. The working memory
  is `GET /api/sessions/{id}/working-memory` (was `…/memory`).
- **agents:** templates and indexes are put by name: `PUT /api/vector-stores/templates/{name}` and
  `PUT /api/vector-stores/indexes/{name}` (were `POST` upserts). Who a resource belongs to is `userId` everywhere
  (a store's and an entry's `owner`, a file's `creator`); a store's `templateName` is `template`, as on create;
  hits and entries name their entry `id`, `type`, `source`, `container` like the selector (were `entityId`,
  `entityType`); a provider is `provider` (was `name`); `/api/memories` filters with `?agentId=` (was `?agent=`).
- **agents:** a transcription job's stream is `GET /api/transcriptions/{id}/stream` (was `…/events`), announced as
  `streamUrl` (was `eventsUrl`); the job no longer answers `channelId`, and a job waiting on other tasks is
  `queued`, never `suspended`. Each of its frames carries its `sequence`, the `lastSequence` to resume from.
- **agents:** the LLM config test answers `finishReason` as the model ended it (`stop`, `tool_calls`, `length`), and leaves it out where there is none (was `STOP`, `""`).
- **agents:** a chat part's `kind` is read as written, `image` or `file` (`IMAGE`, `document` are refused), as is `shared` in `?agentId=`; an unknown `fileId` in a part is a 404 `not_found`, as when attaching or ingesting it (was 400).
- **agents:** `/v1`: an unknown or foreign `conversation` or `previous_response_id` answers 404 `invalid_request_error` with `param` (was a new session without history); not found is `invalid_request_error` (was `not_found`), a refusal 403 `permission_error`, both in OpenAI's shape.
- **agents:** `/v1`: an `interruption_request` names its tool `name` (was `toolName`); a file's `created_at` is when it was stored (was the time of the request), and its content is served with `X-Content-Type-Options: nosniff`.
- **agents:** a `sub_agent_event` frame carries the sub-agent's event as `event` (was `inner`).
- **agents:** a vector store search takes `limit` (was `topK`); a message of `GET …/messages` no longer has the always-null `tokens` (`ManagedMessage.tokens()` is gone in Java too).
- **agents:** voice answers a recording that could not be transcribed with `code: "failed"` (was `nothing_heard`, which stays for silence).
- **agents:** every stream sends the one frame `{sequence?, turnId?, event: {type, …}}`: the user stream's frames are `{event: {type, sessionId, …}}` (were flat), a transcription job's `{sequence, event: {type, text?, language?, error?, code?}}` (were flat, the kind under `status` and as the SSE `event:` name, which no stream sets any more). A transcription job answers `durationMillis`, `createdAt` and with `error` its `code` (were `durationSeconds`, `submittedAt`); its path is `/api/transcriptions/{id}`.
- **workflow:** `/api/workflows` and `/api/workflow-instances` speak as the rest of `/api`: lists come as `{data, hasMore}`, a run's `outcome`, a run's `status` and a streamed step's `state` in lower case, and errors as `{error, code}` (were empty bodies); resuming a run that is not halted answers 400 `invalid` (was 409), one whose workflow is gone 404.
- **agents:** `PATCH /api/sessions/{id}` with an `agentId` there is no agent of answers 404 `not_found` (was 400 `invalid`), as an unknown `fileId` does.
- **workflow:** `POST /api/workflows/{id}/run/stream` sends its frames as every stream does, `{event: {type, …}}` without an SSE event name: `{type: "step", step, stepType, state, error?}` (the step's type was `type`), then `{type: "result", outcome, instanceId, result, error}`.
