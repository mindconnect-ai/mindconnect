---
title: REST API
sidebar_position: 8
---

# REST API

The agent server (`mc-agent-api-app`) exposes the same use cases the Admin UI
runs on, as a plain JSON API under `/api`. It is what the desktop chat client
talks to, and what your own front end would talk to.

```bash
mvn -f agents/platform/spring/mc-agent-api-app/pom.xml spring-boot:run
```

Interactive documentation ships with the server: **http://localhost:8080/swagger-ui.html**,
generated from the same annotations the endpoints carry. The pages below cover
the parts that need more explanation than a signature.

## Authentication

With authentication off (the default) every request runs as the dev user. With
it on, every request needs a bearer token — a personal API token created on the
profile page of the Admin UI, or an access token of the Keycloak realm:

```bash
curl -H "Authorization: Bearer mct_…" http://localhost:8080/api/agents
```

The caller is always the authenticated user; no endpoint takes a user id from
the request. With authentication on, a request without a token, or with one that is
rejected, answers `401` with a `WWW-Authenticate` header and
`{"error": "…", "code": "unauthorized"}` — the API's one [error body](#refusals). In Swagger UI,
**Authorize** takes the token. See [Authentication](./authentication.md).

## Version

`GET /api/version` is the one request answered without sign-in, in every mode
and on every host that serves the API. A client asks it before anything else:

```json
{"version": "0.9.0", "api": 2}
```

`version` is the server's build version, `api` the number of the REST and SSE
protocol. It rises only when a release breaks the API for an existing client —
a path, field or frame removed or renamed, a meaning changed — and stays when
something is added. A server without this endpoint (0.8.4 and earlier) speaks
`1`. Only `GET` is open; the rest of the API asks for sign-in as before. A page
of any origin may read it, whatever `mindconnect.cors.allowed-origins` says.

## Conventions

Three rules hold for every endpoint under `/api` that this page describes:

- **A list is an object.** Every endpoint that answers with a list answers
  `{"data": […], "hasMore": false}`, never a bare array. `hasMore` is `false` everywhere: no
  endpoint pages yet ([Compatibility](#compatibility)).
- **Enum values are lower case with underscores** (`needs_approval`, `tool_call`, `search_index`),
  in bodies, in stream frames and in query parameters, and they are read in that spelling alone:
  an upper-case or unknown value is a `400` (`invalid`) whose message names the values there are.
- **A refusal has one body**, `{error, code}` — see [Refusals](#refusals).

The [workflow API](#workflows) (`/api/workflows`, `/api/workflow-instances`) follows them too.
Stored data is not spelled this way and needs no migration: session files and stores keep their
form. `/v1` is outside these rules; it speaks OpenAI's format.

## Compatibility

The API grows within a protocol number (`api` of [`GET /api/version`](#version)): a release may add
an endpoint, a field, a frame type, an enum value or an error code without raising it. A client
written for this API therefore:

- **skips a frame whose `type` it does not know**, on every stream and on the voice socket, and goes
  on reading;
- **ignores a field it does not know**, in a body and in a frame;
- **takes an enum value it does not know as "something else"** — a `status`, a `kind`, an
  `incompleteReason` — and does not fail on it;
- **goes by the HTTP status where it does not know the `code`** of a refusal;
- **reads `hasMore`** rather than taking a list for complete.

Paging: no endpoint pages today. Every list answers everything there is with `hasMore: false`, and no
list endpoint takes a paging parameter. `hasMore` may become `true` on any list in a later release;
the parameters that fetch the rest come with that release. What looks like paging and is none:
`limit` of `POST /api/vector-stores/stores/{name}/search` is how many hits the search returns, and
`lastSequence` of a stream is where a reattached stream goes on.

What a client sends is read strictly, the other way round: an unknown key or enum value in a
request is a `400` (`invalid`).

## Agents and sessions

| | |
|---|---|
| `POST /api/agents` | create an agent |
| `GET /api/agents` | list them |
| `GET /api/agents/{id}` | one agent |
| `PATCH /api/agents/{id}` | change it — a [merge patch](#changing-by-merge-patch) of what `GET` answers |
| `POST /api/agents/{id}/copy` | duplicate as `{name}-copy` |
| `DELETE /api/agents/{id}` | delete |
| `POST /api/sessions` | start a session for the caller — body `{agentId, workingDirectory?, additionalDirectories?}`; without `workingDirectory` the session works in its own directory under the user's home |
| `PUT /api/sessions/{id}/directories` | change them — body `{workingDirectory, additionalDirectories?}`; a null or blank `workingDirectory` clears it, an absent `additionalDirectories` keeps the current ones, an empty list clears them; 400 where users may not choose directories |
| `GET /api/directories?path=` | one level of the tree the caller may work in: `{root, current, parent, subdirs, truncated}` — the root without `path` |
| `GET /api/sessions?agentId=` | the caller's sessions, newest first — on every agent without `agentId`, for one agent with it; each with `turnId` and `turnStatus` of the turn underway (`queued`, `running`, `waiting`: busy; `interrupted`: waits for an answer), both `null` when idle |
| `GET /api/sessions/{id}` | one of the caller's sessions, as the list shows it, read anew; `agentOutdated` says whether the stored agent changed since the session began (`agent_changed`, `agent_deleted`, `null` while it is as the session took it), `agentChangedInSession` whether the session changed its own copy |
| `PATCH /api/sessions/{id}` | change it — body `{title?, agentId?}`: `title` renames the session, `agentId` has it run on that stored agent from now on, as the agent stands now (the session's own changes to its copy are dropped); answers the session; another key or a value that is no text is a 400 (`invalid`), an `agentId` there is no agent of a 404 (`not_found`) |
| `POST /api/sessions/{id}/fork` | a new session that starts where this one stands, with everything said so far, under the same parent, owner, agent and directories; answers the new session |
| `GET /api/sessions/{id}/messages` | the persisted messages |
| `DELETE /api/sessions/{id}` | delete the session |

`GET …/messages` lists the session's messages, oldest first, each with its
place in the session and the message as the turn wrote it:

```json
{
  "data": [
    {
      "id": "f4e1…", "sequence": 2, "sentAt": "2026-11-25T10:49:00.031Z",
      "message": {
        "id": "f4e1…", "turnId": "t1", "type": "tool_call",
        "content": [],
        "toolCalls": [ { "callId": "call_1", "toolName": "get_current_datetime", "arguments": {}, "tool": "get_current_datetime" } ],
        "metadata": { "callIds": ["call_1"] }
      },
      "durationMillis": null
    }
  ],
  "hasMore": false
}
```

`type` is `user`, `assistant`, `tool_call`, `tool_dispatched`, `tool_result` or
`interruption` — what a call asked before it went on, with `callId`, `toolName`, `kind`
and `details` in `metadata`, and `answer`, `answerId`, `answeredAt` and `timedOut` once it is answered. A
content part names its kind: `{"kind": "text", "text": "…"}`, or
`{"kind": "image", "source": {…}, "detail": "auto"}` (`auto`, `low` or `high`). A tool result carries its
text in `content` and `callId`, `toolName` and `failed` in `metadata`; it is
stored when its call ends, so the results of calls made together stand in the
order the calls ended. `metadata` is a free map and is answered as it is stored.
`sequence` is what `DELETE /api/sessions/{id}/messages?fromSequence=&toSequence=` removes
by.

An agent is answered in the runtime's own shape, `ManagedAgent` — what you read you can send as it
is, and nothing is lost:

```json
{
  "id": "…", "version": 3, "status": "active", "createdAt": "…", "updatedAt": "…",
  "group": "assistants", "icon": "telescope", "welcomeMessage": null,
  "definition": {
    "name": "researcher",
    "description": "Looks things up.",
    "instructions": "You research …",
    "modelSettings": { "model": "agent-default", "temperature": 0.3, "maxOutputTokens": null,
                       "reasoningEffort": null, "extra": {} },
    "tools": [ { "name": "web_search", "deferred": false,
                 "metadata": { "toolBindingId": "…", "needsApproval": true } } ],
    "maxRounds": 20,
    "metadata": { "memory": { "strategy": "compact" }, "skills": ["weekly-report"],
                  "subAgents": ["url-reader"], "callable": true }
  }
}
```

`modelSettings.model` names an LLM config. `metadata` holds what plugins read; each key belongs
to the plugin that reads it, and an agent without the setting has no key:

| key | owner | |
|---|---|---|
| `memory` | `MemoryPlugin` | the working-memory strategy — see [Memory](./memory.md#setting-reference) |
| `maxResultChars` | `ToolResultPlugin` | how long a tool result may be before it is cut, a positive number |
| `reviewers` | `ResponseReviewPlugin` | agents that review the final answer |
| `callable` | `AgentMetadata` | `false` keeps other agents from calling this one |
| `subAgents`, `skills` | `AgentDefinition` | the agents it may hand work to and the skills it may load, by name; no `skills` key means every skill, `[]` none |

A file in `agents/` or a registry entry has the flat shape of [Agent files](./agent-json.md).

`POST` takes an agent in the same shape, laid over a new one; only `definition.name` is needed.
`definition.modelSettings.model` is the installation's default config (`mindconnect.llm.default-config`,
else the only config of `mindconnect.llm.configs`) — the one the admin UI's form of a new agent
shows — and where there is none, a `POST` without a model is refused with `400` (`invalid`).
`definition.maxRounds` is 20, `status` `active` (of `draft`, `active`, `deprecated`), a list or map left out is empty. `id`, `createdAt`, `updatedAt` and `version` are the
server's and ignored. Two tools of one name are refused, so is a
path override (`baseDir`, `mountDir`) outside the namespace's own directory on a server that
confines tools; a bare binding of a tool a plugin offers by itself is dropped, and a tool without
a `toolBindingId` is given one.

### Changing by merge patch

`PATCH /api/agents/{id}`, `PATCH /api/skills/{id}` and `PATCH /api/llm-configs/{id}` take a JSON Merge Patch
([RFC 7386](https://www.rfc-editor.org/rfc/rfc7386)) of the object as `GET` answers it, laid over
the stored one: a member the patch names is set, at every depth; `null` removes it (a list or map
becomes empty, an optional value absent, a number `0`); an array is replaced whole; what the patch
does not name stays.

```json
PATCH /api/agents/{id}
{ "version": 3,
  "definition": { "modelSettings": { "model": "large" }, "metadata": { "reviewers": null } } }
```

changes the model and keeps temperature, output limit and reasoning effort, and takes the
reviewers away. `version` is the version the patch was made from (see
[Concurrent edits](#concurrent-edits)); without it the patch is laid over the agent as stored.
`id`, `createdAt` and `updatedAt` in a patch are ignored. A member the object does not have, at any
depth, and a value of the wrong type are refused with `400` (`invalid`), which names the member. The
patched agent is checked as a new one is; a refused patch changes nothing.

A session is answered as `{id, userId, parentId, agentId, title, type, status,
workingDirectory, additionalDirectories, createdAt, turnId, turnStatus, agentOutdated,
agentChangedInSession}`. `status` says what goes on in it and in
every session beneath it — a sub-agent's, also one in the background:
`busy` (something works — a turn runs, also beside a call that asks already; it
comes first), `needs_approval` (nothing works and a tool call waits for an
approval), `needs_input` (nothing works and the agent asked something else) or
`idle`. A single session is read as it is now; a list shows the
status last found, which is kept with each session whenever it changes.

A server serves any number of namespaces. A call names the one it works in
in the address — `/ns/{namespace}/api/…`, so an OpenAI-compatible client
simply uses `https://host/ns/{namespace}` as its base URL — or in an
`X-Mindconnect-Namespace` header; without either it works in the default
namespace (`mindconnect.namespace`, `local`, `MC_NAMESPACE`), which every
signed-in user may use. The response carries the namespace it worked in under
the same header; naming one the caller is not a member of is a `403`. No
endpoint takes a namespace parameter. Ids travel as their plain value, in
paths and in JSON.

Every user-scoped resource — a session and everything under
`/api/sessions/{id}`, an uploaded file, a workspace, the user stream, a
transcription job — belongs to the authenticated caller, and a request for
someone else's answers 404, exactly like one for an id that does not exist.
No request names its user: a `userId` in a body is refused like any key the body does not have.

Every request body is read strictly: a key the endpoint does not take answers `400` with the code
`invalid`, naming the key and the keys there are. A field left out and a field sent as `null` mean the
same, in requests and in responses: a plain response writes a field without a value as `null`, a
stream frame and a refusal leave it out.
Agents, LLM configs, knowledge-base vector stores and workflows are shared
configuration, open to every authenticated caller; a chat's upload store
(`session-…`) answers only to the chat's user. The Admin UI app, which serves
the same API, lets a [user of the namespace](./admin-ui/deploying.md#who-may-work-where)
chat over their own sessions (`/api/sessions`, `/api/users`, `/api/directories`,
`/api/files`, `/api/memories`, `GET /api/agents`, `/v1/responses` with an agent
as `model`, `/v1/files`) and answers `403` elsewhere; an admin lists every
session of the namespace with `GET /api/sessions?all=true` and opens any of them.

## Concurrent edits

Agents, LLM configs, skills and vector-store templates carry a `version` that
every save raises. Send the version you read with a save to have it refused when
someone else saved in between:

- `PATCH /api/agents/{id}`, `PATCH /api/skills/{id}`, `PATCH /api/llm-configs/{id}` —
  `version` in the patch, next to the fields you change
- `PUT /api/vector-stores/templates/{name}` — the object as you read it, `version` included

A stale version answers `409 Conflict` with the code `stale_version` and both
versions. Read the object again and decide what to keep. Without a `version` a save overwrites whatever is stored — what an
import or a seed wants. A template saved with `"version": 0` is
refused when one of that name exists already.

### Refusals

Every refusal under `/api` answers with one body, whatever it is about — an endpoint's own refusal, an
address no endpoint has, a method or media type an endpoint does not take, a failure of the server:

```json
{"error": "Agent planner was changed meanwhile (edited version 3, stored version 5)",
 "code": "stale_version", "expectedVersion": 3, "storedVersion": 5}
```

`expectedVersion` and `storedVersion` come with `stale_version` alone. The voice socket's `error` event
and the chat stream's `error` frame carry `error` and `code` the same way.

| status | `code` | |
|---|---|---|
| 400 | `invalid` | the request cannot be used: a body that is no JSON, a key the body does not take, a value of the wrong type or spelling, a parameter or part missing, a name, a model or a setting cleared that cannot be, a skill's instructions left empty, a memory setting no turn could run with, a message a guard stops, a malformed `Authorization` header; also a method (405), an `Accept` (406) or a media type (415) the endpoint does not take, with that status |
| 401 | `unauthorized` | the request has no caller: sign in first |
| 403 | `forbidden` | the access policy does not let the caller do this |
| 404 | `not_found` | there is none, or none the caller may see; also an address no endpoint has |
| 404 | `turn_not_running` | no turn runs in the session, so nothing was cancelled or said into one (`POST …/cancel`, `POST …/steer`) |
| 409 | `stale_version` | the object was saved since you read it; nothing was written |
| 409 | `name_taken` | another agent, skill or LLM config has the name |
| 409 | `read_only` | the LLM config comes from the application's configuration, the skill from the caller's own `SKILL.md` files; each is changed there |
| 409 | `unfinished_turn` | the messages to delete belong to a turn that has not ended; cancel the turn first |
| 409 | `wrong_kind` | the answer is of another kind than the question, which stays open |
| 413 | `too_large` | the upload is larger than the server takes; the message names the limits |
| 500 | `failed` | the server could not do it: a file that could not be attached says why; for a failure the server did not expect the message says no more, its log says why |
| 503 | `not_configured` | the application has the capability not configured: vector stores, memory, attachments |

## Errors

The [refusal](#refusals) is the error body of every endpoint under `/api` on this page. What answers
otherwise:

| where | body | status |
|---|---|---|
| `POST …/interruptions/{id}/answer`, nothing waits under the id | the answer's own body, `{turns, notDelivered}` ([Interruptions](#interruptions)) | 404 |
| `/v1` | OpenAI's: `{"error": {"type": …, "message": …}}`, with `param` where one field is at fault | 400 and 404 `invalid_request_error`, 401 `authentication_error`, 403 `permission_error`, 5xx `server_error` |

With authentication on, a `401` or `403` of the sign-in has the body of its API too — the refusal
under `/api`, OpenAI's shape under `/v1` — with the `WWW-Authenticate` header a bearer client expects.

## OpenAI Responses API

The admin UI app also serves OpenAI's Responses API, in OpenAI's own wire
format, so an official OpenAI SDK talks to a Mindconnect agent after a
`base_url` change and nothing else (`mc-agent-api-responses-rest`; no
separate process).

| Endpoint | Purpose |
|----------|---------|
| `POST /v1/responses` | create a response — body as OpenAI defines it: `model`, `input`, `previous_response_id`, `conversation`, `background`, `stream`; with `stream: true` (in the body, where the SDKs put it) the answer is the SSE event stream |
| `GET /v1/responses/{id}` | retrieve a response |
| `POST /v1/responses/{id}/cancel` | cancel one still running |
| `POST /v1/files` | upload a file (multipart `file`, `purpose`) and get its `file_id` for `input_file` / `input_image` parts — the `id` of OpenAI's file object, `{id, object, bytes, created_at, filename, purpose}` |
| `GET /v1/files/{id}`, `GET /v1/files/{id}/content` | the file object, and its bytes |

A user message's `content` may be a string or a list of parts, as OpenAI
defines them: `input_text` (`text`), `input_image` (`image_url` as an
http(s) or `data:` URL, or `file_id`; optional `detail`) and `input_file`
(`file_data` as a `data:` URL with `filename`, `file_url`, or `file_id`). A
URL is fetched by the server: http or https only, at most 25 MB and 30 seconds,
and only from a host whose every address is public — loopback, private,
link-local (the cloud metadata address among them) and unique-local addresses
are refused with a 400, and so is a redirect to one. An operator lets a host
through with `mindconnect.responses.fetch.allowed-hosts`. An image or PDF goes to the model with the
message when its config declares the capability; any other document is
ingested into the session's store and reached through `vector_search`. A part
of another type is refused with a 400 rather than dropped. `image_url` is
also taken in the chat-completions spelling, `{"image_url": {"url": …}}`. A
fetch follows at most 5 redirects, each checked like the first address; one
more is a 400.

Two words mean something else here than at OpenAI. The client's **model**
is an agent or an LLM config: `model: "web-researcher"` has that agent
answer with its prompt, tools and sub-agents; `model: "claude-haiku-default"`
runs the default agent on that model, as a session-level override that
changes nothing for anyone else. A name that is neither is refused rather
than quietly answered by something else. The client's **conversation** is a
session, so `previous_response_id` continues the session that response was
made in.

Responses, conversations and files belong to the authenticated caller, as on
`/api`: someone else's response or file answers `404` with
`{"error": {"type": "invalid_request_error", …}}`, and so does a
`previous_response_id` or `conversation` that is unknown or not the caller's,
with `param` naming it — no new session is started for it. What the caller
may see but not do is a `403` `permission_error`.

Not supported: client-side function tools — this runtime executes tools
inside the turn instead of handing them back to the caller. `tools` in the
request is accepted and ignored. The `output` lists the agent's own tool
calls as `function_call` items, each followed by its `function_call_output`,
and a sub-agent call as a `function_call` named `run_agent`: they are done,
none waits for the client. A `function_call_output` in `input` is refused
with a 400. Also not supported: `instructions` (accepted and ignored; the
agent's own hold), skills, and messages with a role other than `user` in
`input` (the session keeps the earlier turns; continue with
`previous_response_id`). `input` is one item: one user message, or one answer
to a question (below); more is a 400.

An `incomplete` response says why in `incomplete_details.reason`:
`max_output_tokens`, or `max_rounds` — the agent's round cap, under the name a
`done` frame of `/api` gives it; OpenAI has no reason for it.

A turn that waits for an answer ends its response `incomplete` with the reason
`waiting_for_answer`. What it asks is the last of its `output`, one item per
question, also in the stream. OpenAI has no such item; the type is Mindconnect's
own: the [interruption](#interruptions)'s call id as `id`, its `kind`, the tool's `name` and `details`:

```json
{"type": "interruption_request", "id": "call_2", "kind": "tool_approval", "name": "bash",
 "details": {"arguments": {"command": "make deploy"}, "forSession": true}}
```

The answer is the one item in the `input` of the next response: the question's
`id` and either a decision (`approved`, with `remember: "session"`, or `text` as the reason of a rejection) or a reply in
words (`text`), as on the interruptions resource. The same turn goes on, as a
new response; when several questions are open, answer them one after the other:

```json
{"model": "deployer", "previous_response_id": "resp_…",
 "input": [{"type": "interruption_response", "id": "call_2", "approved": true}]}
```

An answer nothing waits for, or of another kind than its question, is a 400
with an `invalid_request_error`; the question of the wrong kind stays open.

A browser app on another origin may call this API, like every REST endpoint
here, once `mindconnect.cors.allowed-origins` names its origin
(`MINDCONNECT_CORS_ALLOWED_ORIGINS=https://a.example,https://b.example`); unset,
only pages of the server's own origin may.

## Chat

A turn is streamed, not awaited. `POST` the user's message and read
Server-Sent Events until the stream ends:

```bash
curl -N -X POST http://localhost:8080/api/sessions/$SESSION/chat \
     -H 'Content-Type: application/json' -d '{"message": "Which of our tools can read files?"}'
```

The body is `{message, parts?}` and JSON alone: any other content type is a
`415` (`invalid`), a body without text and parts a `400`.

To send an image or a document with the message, upload it first
(`POST /api/files`, multipart `file`) and reference it by id in `parts`
— `kind` is `image` or `file`; the file's name, type and size come from the
store:

```bash
curl -N -X POST http://localhost:8080/api/sessions/$SESSION/chat \
     -H 'Content-Type: application/json' \
     -d '{"message": "What is in this picture?",
          "parts": [{"kind": "image", "fileId": "'$FILE_ID'"}]}'
```

A vision model sees the picture with the question; a model that does not
read images gets a placeholder line instead (see
[images and documents as message parts](./images-and-documents.md#images-and-documents-as-message-parts)).
An unknown `kind` is a 400, an unknown `fileId` a 404 `not_found`, as when attaching or ingesting it.

Every frame of the chat stream and of the [session stream](#reconnecting-the-session-stream) is one
JSON object in one envelope:

```json
{"sequence": 129, "turnId": "6f1c…", "event": {"type": "token", "text": "…"}}
```

`sequence` is the event's number on the session's stream — the same number on both streams, so a chat
client whose connection broke goes on with `GET /api/sessions/{id}/stream?lastSequence=129`. `turnId` is
the submitted turn the event belongs to, a sub-agent's event included. A frame that is no event of the
session has no `sequence` (the `attached` frame, the `incomplete` frame) and is not replayed; the
`attached` frame has no `turnId` either. A field a frame does not use is left out — a missing field and
`null` mean the same. `event` names its `type`:

| type | carries |
|---|---|
| `token` | `text` — a piece of the answer as it is generated |
| `thinking` | `text` — a piece of the model's reasoning, before the first `token` of what it led to |
| `asking_llm` | the loop is waiting on the model |
| `tool_call_started` | `callId`, `toolName`, `arguments` — one frame for every call, also when the model asks for several at once |
| `tool_call_result` | `callId`, `toolName`, `result` — the end of the started call with this `callId`, told when it ends: calls that run beside each other answer in the order they end; `durationMillis` is how long it ran, without the time an answer took, absent where nobody measured it |
| `tool_call_failed` | `callId`, `toolName`, `error`, told like a result; `durationMillis` as there, absent also for a call that never ran |
| `sub_agent_started` / `sub_agent_done` | `agentName`, `taskId`, `subSessionId`; `sub_agent_started` also an empty `text`; `sub_agent_done` is sent for every sub-agent that is over, however it ended: `status` says how — `completed`, `incomplete`, `cancelled` or `failed` —, `text` is its answer, `error` why a failed one broke off |
| `sub_agent_event` | `taskId`; `event` is the sub-agent's own event |
| `plugin_event` | `kind`, `details`: an event a plugin defines, such as `review.started` (`reviewer`) and `review.finished` (`reviewer`, `verdict`) of the response reviewers; the runtime passes it on as the plugin told it, and a client that does not know the `kind` passes it by |
| `turn_usage` | `inputTokens`, `outputTokens` — what the turn's own model calls cost, without its sub-agents' |
| `steered` | `text`, `messageId` — a message of the user entered the running turn; show it as the user's |
| `interruption_requested` | a tool call asks a person and waits — whether it may run, a question to the user: `interruption` is the question as [`GET …/interruptions`](#interruptions) lists it, with its `id`, `kind` and `details` and the session and turn that wait — see below |
| `interruption_resolved` | the question no longer waits: `interruptionId` is its id, `status` how it was settled — `approved` or `rejected` for an approval, `timed_out` (nobody answered within the approval time limit, the call was rejected), `answered` for a reply in words, which the call's `tool_call_result` carries; take the card away |
| `incomplete` | chat stream only: `interruptions` — the turn of the frame's `turnId` waits for an answer and nothing of it works any more; the questions open in the session and the sessions beneath it are listed, of every kind (see [Interruptions](#interruptions)) |
| `done` | the turn ended; `status` is how — `completed`, `incomplete` or `cancelled` —, `incompleteReason` why an incomplete one stopped (`max_output_tokens`, or `max_rounds` when the model called tools in the last call its round cap allowed, which could call none); a cancelled turn has the `status` `cancelled` and no `incompleteReason`, wherever it was stopped; `text` is the turn's answer, empty when it ended without one and absent on a cancelled turn; `roundCap` is the agent's round cap when the turn reached it and answered in a last call without tools |
| `error` | the turn failed; `error` is the message, `code` is `failed` — the shape of every [refusal](#refusals) |

A message sent while another turn of the session runs or waits for an answer
stands in line: its turn starts once that one has ended, and its stream stays
silent until then. Nothing of the turn before it is closed — a question stays
open until it is answered, timed out or its turn is cancelled.

While a turn runs, a client can do more than queue the next message:

| endpoint | what it does |
|---|---|
| `POST /api/sessions/{id}/steer` | says the body `{"message": "…"}` — chat's body in text alone — into the running turn, taken up before the model is asked again (the `steered` frame); answers 204, or 404 with the code `turn_not_running` when no turn runs — then nothing happened, and whether to send it with `POST …/chat` instead is the client's choice; `parts` or no text is a 400 (`invalid`), a body that is no JSON a 415 (`invalid`) |
| `GET /api/sessions/{id}/waiting-messages` | what waits to be taken up, oldest first: `{id, kind, turnId, content, createdAt}` — `content` the message's parts, as in a message — `kind` `steering` (said into the turn, not taken up yet) or `follow_up` (waits for its own turn) |
| `DELETE /api/sessions/{id}/waiting-messages/{messageId}` | takes one back: 204, or 404 (`not_found`) when it was taken up or started already |
| `POST /api/sessions/{id}/fork-as-child` | a new session under this one with everything said so far, as `GET /api/sessions/{id}` shows it; a running turn goes along as far as it got and runs on only here |

`POST /api/sessions/{id}/cancel` cancels the turn underway, one that waits for
an answer included, cooperatively: 204 when a turn was signalled, 404 with the
code `turn_not_running` when there is none. The stream then ends with one `done`
frame whose `status` is `cancelled`, once the loop reaches the next cancel check.

The chat stream is the turn's: it follows the turn from its beginning and ends
where its turn stands still, also where the turn waits for an answer with nothing of it working any more — how the
turn stood is read from its stop, not looked up afterwards. What goes on after the answer is on the
session stream, which is the session's and stays open:

| stream | ends when |
|---|---|
| `POST /api/sessions/{id}/chat` — the turn stream | the turn ended (`done`, or `error` when it failed) or it waits for an answer (`incomplete`); also when the client disconnects; never by a time limit, however long the turn runs |
| `GET /api/sessions/{id}/stream` — the session stream | the client disconnects or the session is deleted; never by itself — not when a turn waits, is answered, goes on or ends, not between turns, not for a turn the server starts itself |
| `GET /api/users/{userId}/stream` — the user stream | the client disconnects |
| `POST /api/sessions/{id}/interruptions/{interruptionId}/answer` | no stream: 200 once the answer is delivered |

A stream that stays open gets an SSE comment line every 25 seconds, so a proxy
keeps the quiet connection and the server notices a client that went away.

## Reconnecting: the session stream

The session carries a stream of its own, and a client can attach to it at any
point, with or without a turn running:

```bash
curl -N "http://localhost:8080/api/sessions/$SESSION/stream?lastSequence=0"
```

The first frame is always the `attached` frame:

```json
{"event":{"type":"attached","firstBufferedSequence":1,"latestSequence":128,
 "liveTurnId":"6f1c…",
 "interruptions":[{"id":"call_1","turnId":"6f1c…","kind":"tool_approval","call":{"callId":"call_1","toolName":"bash", …},"details":{…}, …}]}}
```

It says what the buffer still holds, whether a turn is underway
(`liveTurnId` is absent when the session is idle) and what waits for an
answer right now — a client that attaches while a turn waits learns for what
without having seen the `interruption_requested` frame. It has no `sequence`
and no `turnId`. Then the buffered events replay and the stream continues live,
each frame in the [envelope](#chat) of the chat stream:

```json
{"sequence":129,"turnId":"6f1c…","event":{"type":"token","text":"…"}}
```

A frame is a bare SSE `data:` line, without an `id:` or `event:` line — here and
on the turn stream. So the stream resumes by `?lastSequence=` only; a `Last-Event-ID`
header is not read. The user stream and a [transcription](#transcription) job's
stream are written the same way, a [workflow run's stream](#workflows) too; the `/v1`
stream does name its `event:`.

A client that shows whole steps only attaches with `deltas=false` (the default
is `true`): the stream then leaves out the `token` and `thinking` frames, a
sub-agent's included, and nothing else. A turn's `done` frame carries its answer
as `text` on every stream, with `deltas` or without. Text the model writes before
a tool call is not on the stream without deltas; it is in the messages.

Four rules make a client robust:

**Remember `sequence`.** It is what you hand back as `lastSequence` after a
disconnect — of the session stream or of the chat stream, which numbers its
frames alike. Everything after it is replayed. The numbers grow but have gaps:
they count everything that happens in the session, and not all of it is a
frame.

**Check for a gap.** The buffer is finite. If `firstBufferedSequence` is greater
than your `lastSequence + 1`, events were evicted before you came back — reload
`GET /api/sessions/{id}/messages` instead of trusting the tail.

**Watch for the end of a turn.** A turn ends on the session stream with a
`done` frame when it completes, with a `done` frame whose `status`
is `cancelled` when it was cancelled, and with an `error` frame, its `error` saying
why, when it failed — so a client that only watches the session learns that the
turn it shows is over, however it ended.

**Filter by `turnId`** if you care about one turn only. The stream is the
session's, so it spans turns; it stays open across them until you disconnect
or the session is deleted. After a dropped connection, reattaching with the
last seen `sequence` is the intended loop, not an error path.

## The user stream

A session's stream tells you everything about one session, and nothing about
the others. A client that shows a list of sessions — or wants to notify
someone that an agent is waiting for them — needs the opposite: little about
every session, without attaching to any of them. That is the user stream:

```bash
curl -N "http://localhost:8080/api/users/me/stream"
```

The path names the caller: `me`, or the caller's own user id. Any other user
answers 404. Its frames have the shape of every stream's, without a
`sequence` since nothing is replayed: the first is `{"event":{"type":"attached"}}`,
from then on each `event` has a `type` and the `sessionId` it is about:

| type | carries |
|---|---|
| `session_started` | `agentId`, `sessionType` — a top-level session was opened (sub-agent sessions do not announce themselves); `sessionType` is `chat` for a chat and another word for a session a feature opened for itself, which a chat history leaves out |
| `session_titled` | `title` — the session was renamed, or got its generated title after the first exchange |
| `session_status` | `status` — what goes on in the session and every session beneath it now: `busy` (something works, also beside a call that asks already), `needs_approval` (nothing works and a tool call waits for an approval), `needs_input` (nothing works and a question waits for the user's answer) or `idle`; for a question a sub-agent raises, also one in the background after the session's own turn ended, it is the session you see that waits |
| `session_deleted` | — |

With `tasks=true` the stream also tells what the task queue does for the caller — their turns
and the tool calls of those turns, in the namespace of the request:

```bash
curl -N "http://localhost:8080/api/users/me/stream?tasks=true"
```

| type | the task |
|---|---|
| `task_submitted` | was queued |
| `task_started` | was taken up by a worker — on every attempt, a resumed one included |
| `task_suspended` | waits for other tasks, a turn for its tool calls |
| `task_woken` | is back in line |
| `task_state_changed` | got on: its worker noted progress |
| `task_terminal` | ended — `status` says how |

Each carries `taskId`, `status` (`queued`, `running`, `suspended`, `completed`, `failed`,
`cancelled`), the `sessionId` it works for and, for a tool call, the `parentTaskId` of its turn.
The task itself is read over REST:

| | |
|---|---|
| `GET /api/tasks` | the caller's tasks under way, oldest first; `active=false` adds the ended ones the queue still keeps |
| `GET /api/tasks/{id}` | one task: `id`, `type`, `kind` (`turn`, `tool_call`), `status`, `sessionId`, `parentTaskId`, `agentName`, `toolName`, `attempt`, `cancelRequested`, `submittedAt`, `startedAt`, `endedAt`, `error`; another user's task is a 404 |
| `POST /api/tasks/{id}/cancel` | asks a task under way to stop; answers the task as it stands — an ended one stays as it is |

A tool call is a task of its own, so a busy turn frames many of these; a client that only lists
sessions leaves the flag out.

What a turn says is not here, and neither is what it asks. A client that
sees a session turn `busy` attaches to that session's stream if it shows it,
and updates a badge if not; one that sees `needs_approval` or `needs_input` reads the question from
`GET /api/sessions/{id}/interruptions`.

The stream tells what changes from the moment it is attached; nothing is
replayed. A client that was away reads `GET /api/sessions` anew — every
session carries its `status` —, `GET /api/tasks` if it follows the tasks, and attaches again.

:::caution One node
Streams are told live by the server process that runs the turn. Behind a load
balancer over several nodes, a client attached to another node hears neither
the session's stream nor the user stream: run one node, or pin a client to
its node. `turnId` and `turnStatus` of a session are read from the turn and
are right on every node. A turn stream (`POST …/chat`) whose turn runs on another
node carries none of its frames and is not told where the turn stands still: it
stays open until the client leaves.
:::

## Interruptions

A tool call that cannot go on without a person parks, and the turn waits. What
it asks has a `kind`: `tool_approval` — a tool marked "needs approval" asks
whether it may run — or `user_input` — the agent asks the user something with
`ask_user`, and the answer in words is the call's result; a tool may bring a
kind of its own, answered in words too. Every kind is told, listed and
answered the same way.

The chat stream says so twice: `interruption_requested` in the moment a
question is asked, then an `incomplete` frame once nothing of the turn works any
more, with which the chat stream ends. Between the two the calls beside the one
that asks run on: the question is told and listed already and can be answered,
the session still reads as `busy`, and another of the calls may ask too. The
`incomplete` frame lists them all:

```json
{"sequence":6,"turnId":"6f1c…","event":{"type":"interruption_requested",
 "interruption":{"id":"call_1","turnId":"6f1c…","sessionId":"…","kind":"tool_approval",
                 "call":{"callId":"call_1","toolName":"bash","arguments":{"command":"make deploy"},"tool":"bash"},
                 "details":{"arguments":{"command":"make deploy"},"forSession":true}}}}
{"turnId":"6f1c…","event":{"type":"incomplete",
 "interruptions":[{"id":"call_1","turnId":"6f1c…","kind":"tool_approval","call":{"callId":"call_1","toolName":"bash", …}, …}]}}
```

The questions are also there for a client that connects later:

```bash
curl "http://localhost:8080/api/sessions/$SESSION/interruptions"
```

```json
{"data":[{"id":"call_1","turnId":"6f1c…","sessionId":"…","kind":"tool_approval",
  "call":{"callId":"call_1","toolName":"bash","arguments":{"command":"make deploy"},"tool":"bash"},
  "details":{"arguments":{"command":"make deploy"},"forSession":true},
  "messageId":"…","requestedAt":"2026-01-01T10:00:00Z"},
 {"id":"call_2","turnId":"6f1c…","sessionId":"…","kind":"user_input",
  "call":{"callId":"call_2","toolName":"ask_user","arguments":{"question":"Which stage?"},"tool":"ask_user"},
  "details":{"question":"Which stage?"},
  "messageId":"…","requestedAt":"2026-01-01T10:00:01Z"}],
 "hasMore":false}
```

That returns the still-open questions — the ones asked by the agent's own
tools and the ones of the sessions beneath it alike, also a sub-agent's that
runs in the background after the turn that started it has ended. An entry is
the question as the frame carries it — the runtime's own interruption:

| field | |
|---|---|
| `id` | the identity of the question, which the answer names: the `callId` of the call that waits |
| `call` | the call that waits: `callId`, `toolName` — the name the model called —, its `arguments`, and `tool`, the tool that name stands for |
| `kind` | `tool_approval`, `user_input`, or a tool's own |
| `details` | what whoever answers needs to know: for a `tool_approval` the `arguments` the tool runs with and `forSession` — whether allowing it for the session counts, so a client offers that choice only where it does; for a `user_input` the `question` |
| `sessionId`, `turnId` | the session and the turn whose call waits — a sub-agent's when one asks |
| `messageId` | the stored message that asked, absent on `interruption_requested` |
| `requestedAt` | when the question was asked; absent on `interruption_requested`, which is told in that moment |

The answer is a plain request; it has no stream of its own. Its body is a
decision on a `tool_approval`, or a reply in words to every other kind:

```bash
# allow once; with "remember": "session" for the rest of the session
curl -X POST "http://localhost:8080/api/sessions/$SESSION/interruptions/$ID/answer" \
  -H 'Content-Type: application/json' -d '{"approved": true}'
# reject; the text is what the model reads with the refusal
curl -X POST "http://localhost:8080/api/sessions/$SESSION/interruptions/$ID/answer" \
  -H 'Content-Type: application/json' -d '{"approved": false, "text": "not on Fridays"}'
# answer a question of ask_user: the text is the call's result
curl -X POST "http://localhost:8080/api/sessions/$SESSION/interruptions/$ID/answer" \
  -H 'Content-Type: application/json' -d '{"text": "On staging"}'
```

`{"approved": true}` allows exactly this call; with `"remember": "session"` it is
a standing rule for that tool in this conversation, which also releases
sibling calls of the same tool that are already parked — for a question whose
`forSession` is `false` it allows this call only. `text` goes with a decision only as the
reason of a rejection, `remember` only with an approval; without `remember` nothing is remembered, and
`session` is its one value so far. The message of an answered question reads its answer back the same way
(`metadata.answer.remember: "session"`). The response says what became of
the answer:

```json
{"turns": ["6f1c…"], "notDelivered": []}
```

| status | body | |
|---|---|---|
| 200 | `notDelivered` is empty | the call has the answer; `turns` are the turns that go on with it |
| 404 | `notDelivered` names the answer and the `reason`: `[{"answer": {"interruptionId": …, "answer": {…}}, "reason": "not_waiting"}]` | nothing waits under that id: somebody answered first, the approval time limit rejected the call, its turn has ended, or no such call ever asked |
| 409 | a [refusal](#refusals), `wrong_kind` | the question is of the other kind — a reply in words to an approval, a decision to a question — and stays open |
| 400 | a [refusal](#refusals), `invalid` | the body is neither a decision nor a reply, or both, or has other keys than `approved`, `remember` and `text` |
| 404 | a [refusal](#refusals), `not_found`, without `notDelivered` | the session is not the caller's |

The id is enough: the server answers the turn whose call waits, a sub-agent's
when one asks. The turn goes on at once, and the session stream carries it:
the `interruption_resolved` frame, what the tool does — for a question its
`tool_call_result` with the reply —, the answer and the `done` frame — or
another `interruption_requested` whenever a call asks: a second call made in
parallel asks beside the first, without waiting for it to be answered, and
stays open while the first runs. Answer that one the same way. A client that
only had the chat stream attaches to the session stream before it answers —
`lastSequence` the last `sequence` its chat stream carried, filtered by the
`turnId` — so it misses nothing of the continuation.

A turn that asks the user with `ask_user`, from the first frame to its end:

```json
{"sequence":5,"turnId":"6f1c…","event":{"type":"tool_call_started","callId":"call_2","toolName":"ask_user","arguments":{"question":"Which stage?"}}}
{"sequence":6,"turnId":"6f1c…","event":{"type":"interruption_requested",
 "interruption":{"id":"call_2","turnId":"6f1c…","sessionId":"…","kind":"user_input",
                 "call":{"callId":"call_2","toolName":"ask_user", …},"details":{"question":"Which stage?"}, …}}}
{"turnId":"6f1c…","event":{"type":"incomplete","interruptions":[{"id":"call_2","turnId":"6f1c…","kind":"user_input", …}]}}
```

```bash
curl -X POST "http://localhost:8080/api/sessions/$SESSION/interruptions/call_2/answer" \
  -H 'Content-Type: application/json' -d '{"text": "On staging"}'
```

and on the session stream:

```json
{"sequence":7,"turnId":"6f1c…","event":{"type":"interruption_resolved","status":"answered","interruptionId":"call_2"}}
{"sequence":9,"turnId":"6f1c…","event":{"type":"tool_call_result","callId":"call_2","toolName":"ask_user","result":"On staging","durationMillis":3}}
{"sequence":14,"turnId":"6f1c…","event":{"type":"done","text":"Deploying to staging.","status":"completed"}}
```

A new message answers nothing: it [stands in line](#chat) behind the turn that
waits. Answer the question, or cancel the turn.

## Working memory

| | |
|---|---|
| `GET /api/sessions/{id}/working-memory` | the prompt-assembly view: which messages are live, compressed or truncated, plus token accounting |
| `POST /api/sessions/{id}/compress` | summarise older turns to reclaim context; answers `{sessionId, compressedMessages}` — how many messages were compressed |
| `DELETE /api/sessions/{id}/messages?fromSequence=&toSequence=` | drop the messages whose `sequence` is in the range, both ends included; answers `{sessionId, deletedMessages}`; `400` (`invalid`) when `fromSequence` is greater than `toSequence`; `409` (`unfinished_turn`) while the range holds messages of a turn that has not ended — cancel the turn first |

See [working memory](./memory.md) for what the strategies do.

## Transcription

Turning a recording into text is a job, not an answer: the audio is stored,
a task is queued, and the caller gets an id. A long recording outlasts a
comfortable request, providers fail now and then, and the queue behind this
already retries and survives a restart — the same reason transcription
services hand out job ids rather than holding the connection.

```bash
curl -X POST http://localhost:8080/api/transcriptions \
  -F "file=@speech.webm" -F "language=en"
```

The answer is `202` with everything needed to follow the job:

```json
{
  "id": "task_774c0642-…",
  "status": "queued",
  "resultUrl": "/api/transcriptions/task_774c0642-…",
  "streamUrl": "/api/transcriptions/task_774c0642-…/stream",
  "text": null, "language": null, "durationMillis": null,
  "inputTokens": 0, "outputTokens": 0, "error": null, "code": null,
  "fileId": "file-cbec6f35da40…",
  "fileUrl": "/api/files/file-cbec6f35da40…",
  "createdAt": null, "endedAt": null
}
```

- **`model`** names an LLM config of type `speech_to_text`. An alias of that
  name is followed, so an operator decides what serves. Omitted, the config
  named `speech-to-text` does.
- **`language`** and **`prompt`** are optional: the ISO-639-1 code of what is
  spoken, and context that steers the spelling of names.

**Polling.** `GET /api/transcriptions/{id}` answers with the status and, once
it is done, the transcript plus the detected language and the recording's
length in `durationMillis`; a failed job says why in `error`, with
`code: "failed"`. `createdAt` is when the job was submitted. `?wait=30` holds the request until the job ends or the seconds run
out, for a caller who wants the synchronous feel without a polling loop (60
seconds is the cap). Running out is not an error: the answer is then the job
as it stands, and the caller asks again.

**Streaming.** `GET /api/transcriptions/{id}/stream` is Server-Sent Events
of the job, in the frames of every stream: `{sequence, event}`, the `event`'s
`type` one of `queued`, `running`, `delta`, `completed`, `failed`, `cancelled`
(a job waiting on other tasks is `queued`); a `failed` one carries `error` and
`code: "failed"`:

```
data:{"sequence":1,"event":{"type":"queued"}}
data:{"sequence":2,"event":{"type":"running"}}
data:{"sequence":3,"event":{"type":"delta","text":"The"}}
data:{"sequence":4,"event":{"type":"delta","text":" quick"}}
data:{"sequence":5,"event":{"type":"completed","text":"The quick brown fox …"}}
```

A `delta` carries a fragment, not the whole: append them as they come. How
finely they arrive is the model's business — OpenAI's `gpt-4o-transcribe`
models send the text as it forms, `whisper-1` answers in one piece and so
sends a single delta at the end. The events are the same either way, so
client code does not branch on the model. `completed` always carries the
whole transcript and is the authority; a client that only wants the end can
ignore every delta.

The stream opens with the job's state as it is now, so attaching late tells
you what you missed instead of leaving you waiting, and it closes when the
job ends. `?lastSequence=` resumes a dropped connection after the event of that number,
without a gap — though a very long transcript can push the earliest deltas
out of the replay buffer, which is why `completed` repeats the whole text. Each frame
carries its `sequence`: hand back the last one you saw as `lastSequence`. A job that had already
ended answers with its one final frame, numbered `0`.

A config can turn the asking off with the provider parameter `stream: off`,
for an endpoint that rejects fields it does not know.

**The recording stays.** It is an upload in the file store like any other:
`GET /api/files/{id}` for its metadata, `…/content` for the bytes,
`…/usage` for where it is used — `{chats, stores}`: your chats that have it attached or indexed, each
`{id, title}`, and the names of the vector stores you may read that list it —, and
`DELETE /api/files/{id}` when it has served its purpose. Nothing deletes it
for you — a transcript is worth little without the audio behind it, and only
the caller knows when that stops being true. The job's `fileId` and `fileUrl`
come back with the submit answer and with every poll.

A job is readable only by the user who submitted it, and the recording is that
user's file. A job from before requesters were recorded stays readable by
anyone who has its id.

## Voice

Spoken conversations with an agent run over a WebSocket, `/api/voice`:
audio in, transcript, the answer as tokens and spoken back sentence by
sentence. See [Voice conversations](./voice.md).

## Beyond chat

The same server exposes LLM configurations, skills, what agents remember about
the caller (`/api/memories`), the file store, session attachments and the vector
stores under `/api` as well. Those follow plain
CRUD shapes and are best read in the Swagger UI; [More endpoints](#more-endpoints) lists them.
The shapes worth knowing:

`GET /api/sessions/{id}/attachments` lists the attached files with `fileId`,
`name`, `mediaType`, `sizeBytes`, `indexed` — whether the file is in the
session's search index — and `chunks` — the searchable chunks an
ingested file produced, 0 for a file that is not indexed and for an image,
which goes to the model with the next message instead. A session holds one file of a name, so
`DELETE …/attachments/{name}` detaches the file of that `name` and answers 204; the file stays in
the file store.

`POST /api/sessions/{id}/attachments` attaches a file to the session, in one of two ways:

| request | |
|---|---|
| `multipart/form-data` | `file` — the upload, stored and attached in one call; `indexing`, optional |
| `application/json` | `{"fileId": "file-…", "indexing": …}` — a file already in the store (`POST /api/files`); a missing `fileId` is a 400 (`invalid`), one that is unknown or not the caller's to read a 404 (`not_found`) |

`indexing` says whether a document also goes into the session's search index: `search_index`,
`none`, or `as_agent` (the default) — as the session's agent says for its uploads; any other
spelling is a 400 (`invalid`). The answer of an attached file is 200:

```json
{"file": {"id": "file-…", "name": "report.pdf", "mediaType": "application/pdf", "sizeBytes": 48213,
          "createdAt": "2026-11-25T10:49:00.031Z", "userId": "…"},
 "store": "session-…", "message": "…"}
```

`file` is the file as `/api/files` spells it, `store` the vector store it was ingested into, `null`
for a file that is not indexed, `message` what the agent can do with it now. Where only the
ingestion fails the file stays attached, and `message` says why it is not in the index. An attach
that fails answers 500 (`failed`) and leaves nothing attached; an application without attachments
answers 503 (`not_configured`).

A file is spelled the same wherever the API answers one: `id` (the file's own, under `/api/files`)
or `fileId` (a reference to it), `name`, `mediaType`, `sizeBytes`, `createdAt`, and `userId`, whom it
belongs to.

Members, groups and grants are under `/api/access`, for the namespace's managers alone (403
`forbidden` for anyone else). `GET /api/access/members` lists the namespace's members, its admins
first, each as `{email, role}` with the `role` `admin` or `user`; `PUT /api/access/members/{email}`
with `{"role": "user"}` invites that address — somebody who has never signed in included — or
changes a member's role, and answers the member; 400 (`invalid`) where the namespace's rules refuse
it: its creator stays an admin, the open default namespace lists nobody. Groups and grants:
[Permissions](./permissions.md#groups-and-grants). An extension serves an API
of its own under `/api/<id>/**` on a server that loads extensions, as the
Admin UI app does ([Extensions](./extensions.md#route-homes)).

A vector store lists entries — stored files and documents of its own — whose
chunks live once in the namespace's embedding index.
`GET /api/vector-stores/stores/{name}/entries` lists them,
`DELETE …/entries/{id}` takes one off, `PUT …/documents/{id}` writes a
document (`{"chunks": [{"text": …, "metadata": {…}}]}`), and
`POST …/search` takes `query`, `limit`, and optionally `entities` —
`{"id": …}` plus `type`, `source` or `container` where the id alone is
ambiguous — and `filters` — `{"key": …, "op": "eq"|"in"|"gte"|"lte", "values": […]}`, ranges
and lists only on metadata fields declared for the entity type (400 otherwise).
Hits and entries name their entry as the selector does: `id`, `type`, `source`, `container`; a hit
adds `chunkId`, `ordinal`, `text`, `metadata` and `score`, an entry `userId` — whom it belongs to —,
`version` and `chunks`.
`GET …/chunks?entry=&q=&page=&size=` pages through the chunks the index holds of the store's entries, counted
from 0: `{items, page, size, total}`, each item `{entityType, entityId, entryName, chunkId, ordinal, text,
metadata}`; `entry` narrows to one entry, `q` to chunks whose text contains it.
A store answers the `template` it was made from — the key
`POST /api/vector-stores/stores` takes — and its `userId`.
`PUT /api/vector-stores/templates/{name}` and `PUT /api/vector-stores/indexes/{name}` create or
replace the template or index of that name; a `name` in the body is the path's or left out.

Grants address a definition by name: `/api/access/grants/{kind}/{name}`, where `{name}` may be a
pattern (`bank_*`) that stands for every definition of that kind it matches.

An agent and a skill differ in shape on purpose: an agent is answered as the runtime manages it —
`id`, `version`, `status` and the rest around its `definition` — while a skill is one flat object,
its instructions beside its name.

A file in the store is its uploader's (`userId` in the file object).
`GET /api/files` lists the caller's own files; by id, a file answers its
uploader only, and only the uploader deletes it. Files uploaded before
uploaders were recorded have no `userId`: they stay readable by id — chats
and transcripts still point at them — but are not listed and cannot be
deleted through the API. Attaching a file by id, to a chat message or a
session, works only for a file the caller may read.

### More endpoints

Endpoints this page does not describe further. The OpenAPI description of all of them is served
at `/v3/api-docs`, the Swagger UI at `/swagger-ui.html`; both are open without sign-in on
`mc-agent-api-app`.

| | |
|---|---|
| `GET /api/llm-configs`, `GET /api/llm-configs/{id}` | the LLM configs, one config |
| `POST /api/llm-configs` | always creates a config, from the shape `GET` answers; `name` is needed, `id` and `version` are the store's and ignored; answers the config as stored, its key masked |
| `PATCH /api/llm-configs/{id}` | change it by [merge patch](#changing-by-merge-patch), `version` optional; a key left out or sent back masked keeps the stored one; answers the config as stored |
| `DELETE /api/llm-configs/{id}` | delete it, its prices too; 204, or 404 |
| `GET /api/llm-configs/providers` | the providers a config can name — `provider` is the id a config names it by, such as `openai`; a stored config keeps `OPENAI`, and a provider of the application keeps its own id — each with its `additionalParams` |
| `POST /api/llm-configs/{id}/test` | send `{"message": …}` through the config as one user turn; answers `{ok, text, error, inputTokens, outputTokens, durationMillis, finishReason}` — `finishReason` as the model ended it (`stop`, `tool_calls`, `length`), left out where there is none |
| `POST /api/llm-configs/{id}/test-transcription` | test a speech-to-text config: the request body is the recording, its `Content-Type` the audio's, `?filename=` its name; answers the test result with the transcript as `text` |
| `POST /api/llm-configs/{id}/test-speech` | test a text-to-speech config with `{"message": …}`; answers the audio with its `Content-Type`, or 422 with the test result `{ok: false, error, …}` |
| `GET /api/llm-configs/{id}/models` | the models the config's provider serves, asked with the stored key: `{baseUrl, available, error, models}`, each model `{id, label, type?, contextWindowTokens?, loaded?}`; a provider that could not be asked is `available: false` with the `error` |
| `POST /api/llm-configs/models` | the same before a config is saved, from `{provider, baseUrl?, apiKey?, configId?}`; `apiKey` sent as `***` means the key of the stored config `configId`, which is only sent to that config's own base URL; for an admin of the namespace |
| `GET`, `POST /api/llm-configs/{id}/prices` | the prices of a config, add one: `{id, model, validFrom, validTo, currency, inputPerMillion, outputPerMillion, cachedInputPerMillion}`, per million tokens, valid from `validFrom` up to but not including `validTo`; `currency` is `USD` when left out |
| `GET`, `PUT`, `DELETE /api/llm-configs/{id}/prices/{priceId}` | one price, replace it, remove it; a price of another config is 404 |
| `GET`, `POST /api/skills`; `GET`, `PATCH`, `DELETE /api/skills/{id}` | the skills; a [merge patch](#changing-by-merge-patch) changes one; `directory`, where a caller's own `SKILL.md` lies on the server, is always `null` |
| `GET /api/skills/{id}/markdown` | the skill as `SKILL.md`, `text/markdown` |
| `GET /api/memories?agentId=` | the caller's memory entries; `agentId` an agent id or `shared` (lower case; `SHARED` is a 400 `invalid`), all without it |
| `GET`, `DELETE /api/memories/{name}?agentId=` | one entry, of the shared memory without `agentId`; 404 when there is none |
| `GET /api/vector-stores/templates`; `PUT`, `DELETE …/templates/{name}` | the templates a store is created from; `PUT` creates or replaces the one of that name |
| `GET`, `POST /api/vector-stores/stores`; `GET`, `DELETE …/stores/{name}` | the stores; create one with `{name, template}` |
| `GET /api/vector-stores/indexes`; `PUT`, `DELETE …/indexes/{name}` | the indexes the chunks are kept in; `PUT` creates or replaces the one of that name |
| `POST /api/vector-stores/stores/{name}/ingest` | ingest a stored file, `{"fileId": …}`; answers `{fileId, summary}`; 404 (`not_found`) for a file there is none of, 400 (`invalid`) for any other bad argument |
| `GET /api/tools`, `GET /api/tools/{name}` | the tool catalog of the namespace, by group, subgroup and name: `description` and `parametersSchema` as a model is told, `overridesSchema` what an agent's binding may set, `enabled` false where the namespace switched the tool off, `unavailableBecause`, `connectionProvider`; the tools that start sub-agents are in the group `agents` |
| `GET`, `PUT`, `DELETE /api/tools/{name}/settings` | what the namespace changed about a tool — `{enabled, description, parameterDescriptions, usersMayAdd}`, null where the tool's default holds; `PUT` replaces them, `DELETE` resets them; changing is for the namespace's managers (403 `forbidden` otherwise) |
| `POST /api/tools/{name}/test` | runs the tool once as the caller, outside of any chat, with the body's JSON object as arguments — for real; answers `{ok, text, error, durationMillis}`; for the namespace's managers |
| `GET /api/user-tools/offers` | what a user may add to their own chats: `{toolName, label, set, tools, connectionProvider}`, a set standing for all of its `tools` |
| `GET`, `POST /api/user-tools`; `GET`, `PUT`, `DELETE /api/user-tools/{id}` | the caller's own tools — `{toolName, alias?, description?, params?, enabled?, needsApproval?, members?}`; `PUT` replaces everything but `toolName`; another user's tool is a 404 |
| `GET /api/me` | who the caller is: `userId`, `displayName`, `email`, the `namespace` of the request and `managesNamespace`, the chosen `timeZone` and the `effectiveTimeZone` their agents read times in |
| `PUT /api/me/time-zone` | `{timeZone}`, an id such as `Europe/Zurich`; answers the profile |
| `GET /api/me/variables`; `PUT`, `DELETE /api/me/variables/{name}` | the caller's variables, which a config refers to as `${NAME}` — names only, a value (`{value}`) goes in and never comes back |
| `GET`, `POST /api/api-tokens`; `DELETE /api/api-tokens/{id}` | the caller's API tokens; `POST {name, expiresAt?}` answers `{token, secret}`, the secret this once |
| `GET /api/connections/providers` | the services the installed tools ask an account for: `form` is the JSON schema an account is added with (a `password` field is a secret), null where `signIn` in a browser is the only way; `multiple`, `testable` |
| `GET`, `POST /api/connections`; `GET`, `PUT`, `DELETE /api/connections/{id}` | the caller's accounts — `{provider, label?, values}`; answered with `key`, `state`, `settings`, `isDefault`, `signedIn`, never a password or token; a secret left out of a `PUT` keeps the stored one |
| `POST /api/connections/{id}/test`, `POST …/{id}/default` | test an account (`{ok, message, connection}`); make it the one a tool uses when a call names none |
| `GET /api/namespaces`, `GET /api/namespaces/{id}` | the namespaces the caller is in: `id`, `name`, the caller's `role` (`creator`, `admin`, `user`, or `everyone` for the open default namespace), `members`, `createdAt`, `current` (this request works in it), `selected` (a request that names none works in it); one the caller is not in is a 404 |
| `POST /api/namespaces` | create one, `{id, displayName?}`; 403 (`forbidden`) where the installation does not let the caller create namespaces |
| `POST /api/namespaces/{id}/select`, `POST …/{id}/leave` | make it the namespace of the caller's requests that name none; leave it |
| `DELETE /api/namespaces/{id}` | remove it with everything in it — agents, sessions, files, workflows, vector stores, MCP servers; only its creator may, and the default namespace stays (400 `invalid`) |
| `GET /api/namespaces/{id}/variables`; `PUT`, `DELETE …/variables/{name}` | the namespace's variables, for its admins — names only, a value (`{value}`) goes in and never comes back |
| `GET /api/sessions/{id}/agent` | the agent the session runs on: its own copy of a definition, in the shape of an agent's `definition` |
| `PATCH /api/sessions/{id}/agent` | change that copy by [merge patch](#changing-by-merge-patch) — `modelSettings.model`, `instructions`, `tools`, `subAgents`; only this session changes, the stored agent stays, and the session answers `agentChangedInSession` from then on |
| `GET /api/sessions/{id}/metadata`, `PUT /api/sessions/{id}/metadata/{key}` | what clients keep about a session under keys of their own; `PUT` takes `{value}` and answers the metadata. The chat files a session in a section as `chatSection`. The entries the runtime keeps there itself (title, agent, attachments, status, directories) are neither answered nor set: 400 |
| `POST /api/directories` | create a directory to work in from `{parent?, name}`; answers it as `GET /api/directories` lists one |
| `GET /api/sessions/{id}/workspace/roots` | the directories the session's files lie under: its working directory, its additional directories and its own directory, or the workspace an environment server keeps for it |
| `GET /api/sessions/{id}/workspace/files?root=&path=` | one directory: `{root, path, entries, truncated}`, each entry `{name, path, directory, size, modified}`; `path` is relative to the root, the root itself without one |
| `GET`, `PUT`, `DELETE /api/sessions/{id}/workspace/content?root=&path=` | download a file, replace its text (the body, `text/plain`), delete a file or a folder with everything in it; a path that leaves the session's roots is 404 |
| `GET /api/sessions/{id}/workspace/zip?root=&path=` | a directory as a zip; 413 when it holds more than an archive may |
| `GET /api/sessions/{id}/children` | the sessions directly under a session, as a list shows them: its forks as a child and the sessions of its sub-agents; a sub-agent's session names the call that started it as `parentToolCallId`, the `callId` of the parent's tool call, so a client draws it where that call stands |
| `GET /api/sessions/{id}/usage` | what the session used and cost, its sub-agent sessions included: `{usage, cost, costByModel}` — `usage` the tokens in `total` and `byModel`, `cost` the `amountByCurrency` and the `unpriced` usage no price covers, `costByModel` one cost per entry of `usage.byModel` |
| `GET /api/agents/{id}/usage` | the same over the caller's own sessions of an agent |
| `GET /api/sessions/{id}/traces` | the traced model calls of the session and the sub-agent sessions under it, without bodies: `{id, sessionId, turnId, parentTurnId, depth, agentName, startedAt, durationMillis, llmConfigName, modelName, promptTokens, completionTokens, cachedPromptTokens, reasoningTokens, finishReason, errorStatus, cost}`; `cost` is what the call cost at the stored prices, absent for a call that names no model or used no tokens; 503 (`not_configured`) where calls are not traced |
| `GET /api/sessions/{id}/traces/{traceId}` | one call, also with the `requestJson` sent, the `responseEvents` received and the `errorBody` of a failed call; a call of another session is 404 |
| `GET`, `DELETE /api/sessions/{id}/todos` | the todo list the agent keeps for the session, `{items, updatedAt}` with items `{id, content, activeForm, status, order}`; clear it, for who may write to the session |
| `POST /api/sessions/{id}/sub-agents/{agentName}/test` | try an agent as a sub-agent of the session with `{message}`: runs it in a child session that is deleted afterwards and waits up to three minutes; answers `{outcome, text, asked, durationMillis}`, `outcome` `answered`, `asked` or `failed`; for who may write to the session |
| `GET /api/about` | the build the server runs: `{version, builtAt, commit, branch, changelog}`, `changelog` the section of that version as Markdown; a field is absent where the build does not carry it |
| `GET /api/user-memories?user=&agentId=` | what agents remember about the users of the namespace: every user's entries for who may read every user's sessions, the caller's own for anybody else; `agentId=shared` narrows to the memory all of a user's agents share |
| `GET`, `DELETE /api/user-memories/{userId}/{name}?agentId=` | one entry of a user, read or deleted; 404 for one the caller may not see |
| `GET /api/notifications` | the caller's open notifications: `{data, unreadCount, actionRequired}`, each `{id, key, level, title, body, actionLabel, actionHref, createdAt, readAt}`; reading the list marks nothing read |
| `POST /api/notifications/read` | mark them read; answers the list |
| `DELETE /api/notifications/{id}`, `DELETE /api/notifications` | dismiss one, dismiss all (`{dismissed}`) |
| `GET /api/extensions`, `GET /api/extensions/{id}` | the extensions as the namespace sees them, for an admin of the namespace: `{id, name, version, description, vendor, enabledByDefault, enabled, origin, canDecideHere, brand}`; `origin` says whose decision `enabled` is — `operator`, `brand_locked`, `namespace`, `brand` or `default` |
| `PUT`, `DELETE /api/extensions/{id}/activation` | switch an extension on or off in the namespace with `{enabled}`, take that decision back; 400 where the operator or a locked brand has decided |
| `PUT`, `DELETE /api/extensions/{id}/brand-activation` | the same for the namespace's brand, with `{enabled, locked}`; `locked` keeps the brand's namespaces from deciding otherwise |
| `GET /api/registries`, `GET /api/registries/{id}` | the repositories agents, skills, workflows and LLM configs are installed from, for an admin of the namespace: `{id, name, owner, repo, ref, indexPath, tokenEnvVar, baseUrl, enabled}`; `tokenEnvVar` names the variable a token is read from, never the token |
| `PUT`, `DELETE /api/registries/{id}` | add or replace a registry, remove it (what was installed from it stays) |
| `POST /api/registries/{id}/refresh` | read the registry's index anew |
| `GET /api/registries/{id}/entries?q=&type=` | what the registry offers, each `{entry, installable, present}`; `type` is `llm-config`, `agent`, `workflow`, `skill` or `package` |
| `POST /api/registries/{id}/entries/{entryId}/install?overwrite=` | install an entry, a package with everything in it, as an admin of the namespace; answers the report `{sourceId, entryId, items}`, an item that failed is in the report |
| `DELETE /api/registries/{id}/entries/{entryId}` | remove what the entry installed; answers the same report |
| `GET /api/initial-data-updates` | what this version ships that the namespace lacks or holds differently: `{id, type, name, status, diffs}`, each diff `{field, before, after}`; a key's value is never in a diff |
| `POST /api/initial-data-updates/apply?id=&field=` | save the shipped record over the stored one, or only one field of it |
| `POST /api/initial-data-updates/apply-all` | apply every pending update; answers `{applied}` |
| `GET /api/mcp-servers`, `GET /api/mcp-servers/{id}` | the MCP servers of the namespace: `{id, displayName, description, enabled, toolNamePrefix, target, updatedAt, toolCount}`, `toolCount` the tools the gateway offers of it now; `target` has a `type` — `docker` (`image`, `mounts`, `env`, `runFlags`, `command`), `process` (`command`, `env`) or `http` (`url`, `headers`) — and the values of `env` and `headers` are answered as `***` |
| `PUT`, `DELETE /api/mcp-servers/{id}` | register or replace a server, remove it; `toolNamePrefix` is fixed once the server is registered, and a value of `env` or `headers` sent as `***` keeps the stored one, as long as the target still names the stored image, command or URL |
| `POST /api/mcp-servers/{id}/probe` | connect to a server as the body describes it, storing nothing: `{ok, message, tools, durationMillis}` |
| `GET /api/mcp-servers/{id}/tools`, `POST …/tools/refresh` | the tools the server offered when last asked, `{fetchedAt, tools}`; ask it anew |
| `GET /api/mcp-servers/catalog?q=` | servers a public catalog lists, each with the `target` to register it with (its values as the catalog gives them, not masked), the `requiredEnv` to fill in and a `suggestedToolNamePrefix`; 503 (`not_configured`) without a catalog |
| `GET /api/access/members`, `PUT /api/access/members/{email}` | the namespace's members and their roles (above) |
| `GET /api/access/groups`; `GET`, `PUT`, `DELETE /api/access/groups/{group}` | the groups, one group with its members |
| `GET`, `PUT`, `DELETE /api/access/grants/{kind}/{name}` | the grants on a definition — see [Permissions](./permissions.md#groups-and-grants) |

### Workflows

The workflow API speaks as the rest of `/api`: lists as `{data, hasMore}`, values in lower case,
refusals as `{error, code}` — `not_found` (404), `invalid` (400), `forbidden` (403).

| | |
|---|---|
| `GET /api/workflows` | the workflows, each `{id, name, steps}` — `steps` how many it has |
| `GET`, `PUT`, `DELETE /api/workflows/{id}` | the workflow document, each step naming its `type`; `PUT` takes what `GET` answers, creates or replaces, and answers `{id, name, steps}`; a body that is no workflow is a 400 (`invalid`); `DELETE` answers 204 |
| `POST /api/workflows/{id}/run` | run it and wait — the body is the run's parameters as one JSON object, or none; `?persist=true` keeps a finished run too; answers the run result |
| `POST /api/workflows/{id}/run/stream` | the same as Server-Sent Events (below) |
| `GET /api/workflows/{id}/instances` | the workflow's stored runs: the halted ones, and the finished ones kept with `persist=true` |
| `GET`, `DELETE /api/workflow-instances/{instanceId}` | one stored run; `DELETE` answers 204 |
| `POST /api/workflow-instances/{instanceId}/resume` | go on with a halted run — the body its parameters (a form's values); answers the run result; 400 (`invalid`) for a run that is not halted, 404 (`not_found`) when its workflow is gone |

A run result is `{outcome, instanceId, result, error}`: `outcome` is `success`, `halted` or
`error`; a halted run names the `instanceId` to resume, a failed one says why in `error`.

A stored run is `{instanceId, workflowName, workflowId, startedBy, status, startedAt, suspendedAt}`,
its `status` `halted`, `finished` or `error`, the two times in epoch milliseconds.

The run stream sends frames as every stream of `/api` does, `{"event": {"type": …}}`, without an SSE
`event:` name and without a `sequence`: a `step` frame when a step starts and when it ends — `state` is
`running`, `finished` or `error`, the last with `error` — and one `result` frame that carries the run
result, with which the stream ends:

```
data:{"event":{"type":"step","step":"greet","stepType":"assignvariables","state":"running"}}

data:{"event":{"type":"step","step":"greet","stepType":"assignvariables","state":"finished"}}
```

The last frame is `{"event": {"type": "result", outcome, instanceId, result, error}}`.
