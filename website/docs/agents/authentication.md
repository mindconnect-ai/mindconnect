---
title: Authentication
sidebar_position: 9
---

# Authentication

Who may call an installation, and as whom. Both apps — the Admin UI
(`mc-agent-admin-ui-app`, which also serves the REST API and the OpenAI
Responses API) and the agent server (`mc-agent-api-app`) — know the same two
modes.

| Mode | Switched on by | Every request runs as |
|---|---|---|
| **Off** (default) | — | the dev user, `MC_DEV_USER` (default `mc_user`) |
| **On** | Admin UI: the `keycloak` Spring profile · agent server: `MC_AUTH_ENABLED=true` | the authenticated user; without authentication, nothing is answered but [`GET /api/version`](./rest-api.md#version) |

With authentication on, a few things besides `GET /api/version`
(`{"version": "…", "api": 2}`) are still open, none of them data: in the Admin
UI the sign-in page (`/shell/sign-in`) with the logo it shows (`/branding/**`,
`/img/**`) and the *no access* page; on the agent server the OpenAPI
description and Swagger UI (`/v3/api-docs/**`, `/swagger-ui/**`); on both
`/.well-known/mc-virtual-env/jwks.json`. Neither app has a health endpoint —
they bring no Spring Boot Actuator.

The user id is the identity provider's `preferred_username` — for a browser
login, a JWT and an API token alike, so a user's sessions are the same whichever
way they come in.

## Browser login

The Admin UI signs users in with Keycloak (OIDC, authorization code). The
tokens stay on the server; the browser holds an `HttpOnly` session cookie, and
writing requests carry the `X-XSRF-TOKEN` header the UI sends on its own. See
[Admin UI → Keycloak login](./admin-ui/deploying.md#optional-keycloak-login-for-deployments)
for setting up the realm.

Signing in is the app shell's, which frames the Admin UI: a browser nobody is
signed in with lands on `/shell/sign-in` and signs in with a click there, so a
sign-in the provider refuses ends on that page with a note. `/shell/sign-out`
and `/admin/logout` both sign out, at the provider too. With
`MC_SHELL_ENABLED=false` the Admin UI frames itself and signs in as it did
before the shell: its own `/login` page, branded per host, with `/`, `/js/**`
and `/css/**` open.

## Programs: a bearer token

`/api/**` and `/v1/**` take a bearer token and nothing else. The Admin UI's
browser session does not count there, so they ask for no CSRF token either:

```bash
curl -H "Authorization: Bearer $TOKEN" https://app.example.com/api/agents
```

Without a token, or with one that is not accepted, the answer is `401` with
`WWW-Authenticate: Bearer` and a JSON body saying why:

```json
{"error":"Invalid, expired or revoked API token","code":"unauthorized"}
```

Swagger UI in the Admin UI's API section calls the API the same way: enter a
token under **Authorize**, and *Try it out* sends it.

Two kinds of token are accepted.

### Personal API tokens

Created by the user themself: click the avatar in the header → **API tokens** →
**New token**, give it a name and a lifetime (30 days, 90 days, a year, or no
expiry). The secret (`mct_…`) is shown **once**, in the dialog that follows;
the installation keeps only its SHA-256 hash and the first characters, so a
lost token cannot be displayed again — create a new one. A token acts with its
owner's rights and nobody else's; **Revoke** ends it at once.

Tokens are stored with the rest of the installation's data
(`<data>/system/api-tokens/` or the `mc_api_token` table), for all its
namespaces, so an agent server sharing the Admin UI's data directory or database
accepts the tokens created there.

### JWTs of the identity provider

An access token of the configured realm works too, as long as it carries a
`preferred_username` claim. The signature is checked against the realm's
published keys, as are the issuer and the lifetime; the realm's metadata is
fetched with the first token, so the app starts while Keycloak is still coming
up.

| Setting | Variable | Default |
|---|---|---|
| `mindconnect.auth.jwt.issuer-uri` | `KC_ISSUER_URI` | Admin UI: the login realm · agent server: _(none — JWTs rejected, API tokens still work)_ |
| `mindconnect.auth.jwt.audiences` | `MC_JWT_AUDIENCES` | _(empty — any audience)_ |

Keycloak puts `account` into `aud` by default. To accept only tokens meant for
this installation, add an audience mapper to the client that issues them and
list that audience in `MC_JWT_AUDIENCES`.

## What a caller can reach

Everything that belongs to a user answers only to that user: sessions and all
that hangs off them (chat, stream, history, memory, open questions, attached files),
the user's workspace files, uploaded files, transcriptions, and the responses
of the Responses API. Somebody else's id is answered exactly like an id that
does not exist — `404` — so an id seen in a URL or a log opens nothing.

The configuration — agents, LLM configs, knowledge-base vector stores,
workflows, skills, MCP servers — belongs to a namespace and is shaped by its
admins; its users chat with it (see
[Who may work where](./admin-ui/deploying.md#who-may-work-where)).

### The open default namespace

Out of the box the default namespace (`mindconnect.namespace`, `local` unless
configured) is **open**: every signed-in user works in it, and every one of
them is an **admin** of its configuration there. What a user leaves behind
stays theirs, though: being admin of an open namespace is not overseeing the
other people who sign in to it.

| What | Who sees it in an open default namespace |
|---|---|
| Their own sessions, chat, history, files, uploads, API tokens | only the owner, as everywhere |
| Agents, LLM configs, workflows, skills, MCP servers, LLM prices — read and change | every signed-in user |
| The long-term memory agents keep about a user (Admin UI **Memories**, an agent's **Memory** tab) — read and delete | only that user |
| A session's usage and cost, working memory (also compress it), LLM traces with the full prompts and answers, to-do list (also clear it) | only the session's owner |

Without sign-in (`mindconnect.auth.enabled=false`, the dev mode) every request
runs as the one dev user, who still sees all of it, sessions of other owners
included — for example those a command-line runtime opened on the same data.

**To close it**, name the default namespace's admins — `MC_NAMESPACE_ADMINS`
(property `mindconnect.namespace-admins`), a comma-separated list of e-mail
addresses ([Environment variables](./environment-variables.md)). From then on
only the named people and those an admin invites get in, as admins or as
users; an account listed nowhere is shown `/no-access` (the API answers `403`).
An admin sees the **Memories** of every user and the usage, memory and traces
of anybody's session; a user who is no admin there sees none of that and does
not change the configuration.
Existing data stays where it is: whoever is let in finds it as before.

A chat's upload store (`session-…`) is not configuration: it holds what one
user attached to one chat. The vector-store API and the Admin UI's vector-store
pages neither list it for anyone else nor let them search, fill or delete it,
and no store can be created under such a name. Ingesting a stored file into
any store takes only a file the caller may read.
