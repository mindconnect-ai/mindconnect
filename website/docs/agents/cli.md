---
title: CLI client
sidebar_position: 7
---

# CLI client

`mc-agent-cli` is a terminal chat client for the agents. By default it runs
**locally** — the agent runtime is embedded in the CLI process, so you don't
need a separate server. It can also connect to a remote agent server.

## Run it

```bash
mvn -f agents/platform/spring/mc-agent-cli/pom.xml spring-boot:run
```

On start it shows whether it's in **local** or **remote** mode, lets you pick
an agent, and resumes or starts a session. It remembers where you were (agent
and session) and jumps straight back in on the next start; in the session
picker, `/delete <n>` removes a stored session.

## Environment variables

The CLI reads the same [environment variables](./environment-variables.md) as
the rest of the agents area — export them in your shell before starting:

```bash
export ANTHROPIC_API_KEY=sk-ant-...   # or OPENAI_API_KEY / GEMINI_API_KEY / …
export TAVILY_API_KEY=tvly-...        # only if you use the web_search tool
```

:::note No encryption key needed
Unlike the Admin UI, the CLI does **not** require
`MINDCONNECT_ENCRYPTION_SECRET_KEY` — it reads provider API keys straight from
the environment and stores nothing encrypted.
:::

## Local vs. remote mode

By default the CLI runs in **local mode** (embedded runtime). To talk to a
running agent server instead, set the remote URL in
`agents/platform/spring/mc-agent-cli/src/main/resources/application.yaml`:

```yaml
mindconnect:
  remote:
    url: http://localhost:8080
```

A server with authentication switched on also needs a token: set
`mindconnect.remote.token` (or the environment variable `MC_REMOTE_TOKEN`) and
the CLI sends it as `Authorization: Bearer <token>` with every request. The
server works out the user from that token; `mindconnect.user.id` only names
the owner of local-mode data.

## Using the CLI

Once you're in a session, just type a message and press Enter to send it to the
current agent. Everything starting with `/` is a command.

### Conversation

| Command | What it does |
|---------|--------------|
| `<message>` | Send a message to the current agent |
| `/history` | Show the conversation (chat messages only) |
| `/history <n>` | Show only the last `<n>` chat pairs |
| `/memory` | Show full context: system prompt + current window + token usage |
| `/compress` | Summarise everything before the last turn — for an agent whose [memory](./memory.md) keeps a summary |

When a tool needs an approval, the turn waits and the CLI asks: in local mode
answer at the keyboard — `y` allows the call once, `a` allows the tool for
the rest of the session, `n` denies it — then Enter.

### Tools & inspection

| Command | What it does |
|---------|--------------|
| `/tools` | List the tools available to this agent |
| `/tool-calls` | Tool calls for the current turn (since your last message) |
| `/tool-calls all` | All tool calls in this session |
| `/tool-calls <n>` | The last `<n>` tool calls |
| `/messages` | Messages for the current turn |
| `/messages all` | All messages in this session |
| `/messages <n>` | The last `<n>` messages |
| `/message <seq>` | Full details of a message by sequence number |

### Managing messages

| Command | What it does |
|---------|--------------|
| `/delete-message <seq>` | Delete a single message |
| `/delete-message <from>-<to>` | Delete a sequence range (inclusive) |
| `/delete-message <from>-last` | Delete from `<from>` to the end |
| `/delete-message last-<n>` | Delete the last `<n>` messages |

### Sessions & navigation

| Command | What it does |
|---------|--------------|
| `/new` | Start a new session (keep the same agent) — in local mode it works in the directory the CLI was launched in |
| `/cd <dir>` | Change the session's working directory (`~` and relative paths allowed; `/cd` alone clears it). The file tools and `bash` work there from the next message on, and the model is told |
| `/add-dir <dir>` | Let the tools reach one more directory by absolute path, beside the working directory |
| `/dirs` | Show the session's working and additional directories |
| `/sessions` | List and switch to another session |
| `/back` | Return to agent selection |
| `/help` | Show the command help |
| `/quit` (or `/exit`) | Exit the CLI |

## Where data lives

In local mode the CLI persists under one root, `mindconnect.data.base-dir`
(default `data`):

- `data/system/agents` — agent definitions
- `data/system/llm-configs` — LLM configs
- `data/conversations/<conversationId>/` — conversation history, incl. `traces/`
- `data/<namespace>/sessions/<sessionId>/` — a session: `session.json`, its
  working memory and its `workspace` files
- `data/<namespace>/users/<userId>/workspace` — the user's own workspace files

One process serves a namespace: a second process opening the same namespace of
the same data directory (the Admin UI, say, while the CLI runs in local mode)
stops at startup with a message saying so.

The user id defaults to `mindconnect.user.id` from `application.yaml` — override
it to keep data per user.

## When to use the CLI vs. the Admin UI

- **CLI** — fast, scriptable, great for development and trying agents locally.
- **[Admin UI](./admin-ui/index.md)** — visual: configure agents, inspect working
  memory, traces, todos and the workspace.

## The local harness without Spring

`mc-agent-cli-local` is a smaller coding harness on `LocalSessionRuntimeBuilder`
(`mc-agent-local`): no server, no Spring, no management. It works in the
directory it is started in, everything of the user's under `~/.mindconnect`.

```bash
mc-local [--agent NAME] [-p PROMPT]
```

- The model is OpenAI's, from `OPENAI_API_KEY`; which one, the `model` field of
  `~/.mindconnect/settings.json` says (`gpt-5-mini` where it names none). The
  `MC_MODEL` environment variable is gone.
- `--agent NAME` looks in the project's `.mindconnect/agents/NAME.md`, then in
  `~/.mindconnect/agents/NAME.md`, then for the built-in `assistant`. There are
  no stored agents.
- `file_write`, `file_edit` and `bash` ask first. "Always" is written to
  `~/.mindconnect/settings.json` under `projects` and the project's directory;
  a project's own `.mindconnect/settings.json` may only narrow (its `ask` and
  `deny` apply, its `allow` and model are ignored). See
  [Settings files](./embedding.md#settings-files).
