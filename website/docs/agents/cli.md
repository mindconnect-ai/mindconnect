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

## `mc`: the runtime as a shell command

`mc-agent-command-app` is a command-line tool without Spring for scripts: every
call is one command in its own process. It returns at once with a result and an
exit code. A turn that needs an approval or an answer comes back saying so, and
the script answers with a second call. It is built on `ManagementRuntimeBuilder`
with its file stores. A turn that waits survives the end of the process.

```bash
mvn -o install -f agents/platform/mc-agent-command-app/pom.xml
agents/platform/mc-agent-command-app/mc help     # or link the script into a directory on the PATH
```

The script runs `java -jar` on the module's
`target/mc-agent-command-app-<version>-jar-with-dependencies.jar`, adding any
JVM options from `MC_JAVA_OPTS`.

### The home

`--home DIR`, else `$MC_HOME`, else `~/.mindconnect`. It holds the user's
`AGENTS.md`, `skills/`, `agents/`, `settings.json` (permission rules, "always"
approvals, the default `model`), `llm-configs/` and the data under `data/`
(namespace `local`, user `local`). A session also reads the files of its
working directory: `AGENTS.md`, `.mindconnect/skills`, `.mindconnect/agents`
and `.mindconnect/settings.json`. `file_write`, `file_edit` and `bash` ask
first. An approval has no time limit.

The models are the `llm-configs/*.json` files in the format of the Spring CLI's
seed files (`initial-data/llm-configs`). `${VAR}` placeholders are resolved from
the environment when the model is called. The default is the `model` of
`settings.json`, else the first config by file name. Without configs the model
is OpenAI's `gpt-5-mini` with the key from `OPENAI_API_KEY`. `ask` and `resume`
check that the default config's key is set before a turn starts, and exit with
2 if it is not.

### Commands

| Command | What it does |
| --- | --- |
| `mc session open [--agent NAME] [--dir DIR]` | opens a session and prints its id; `--dir` defaults to the current directory; the agent is looked for in `<dir>/.mindconnect/agents/NAME.md`, `<home>/agents/NAME.md`, the stored agents, then the built-in `assistant` (the default) |
| `mc session list` | the sessions, newest first |
| `mc session show <id> [--messages]` | one session, with its messages if asked |
| `mc session fork <id> [--child]` | a new session with everything said so far; prints its id |
| `mc session rename <id> <title>` | gives a session a title |
| `mc session delete <id>` | deletes a session and the sessions under it |
| `mc ask <session> "text"` | runs a turn until it has ended or waits; text mode streams the answer |
| `mc resume <session> --approve ID [--always] \| --reject ID "why" \| --answer ID "text"` | answers what the turn waits for (repeatable) and runs it on, as `ask` |
| `mc pending <session>` | what waits for an answer, sub-agents' sessions included |
| `mc cancel <session>` | ends the session's unfinished turn |
| `mc agent list`, `mc agent show <name>` | the stored agents |
| `mc help` | the usage text |

Global options: `--home DIR`, `--json` (one JSON object instead of lines) and
`--wait SECONDS` (wait for a data directory another process holds). An `ask` in
a session whose turn waits for an answer is refused with exit 2: answer it with
`resume` or end it with `cancel` first.

### The result of `ask` and `resume`

```json
{"sessionId": "...", "turnId": "...", "status": "needs_approval", "text": null,
 "interruptions": [{"id": "call_1", "kind": "tool_approval", "sessionId": "...",
                    "tool": "bash", "arguments": {"command": "make deploy"}, "question": null}],
 "usage": {"inputTokens": 1234, "outputTokens": 56}, "error": null}
```

`status` is `done`, `needs_approval`, `needs_input`, `failed` or `cancelled`. A
turn that ends without an answer (the round cap) is `failed`, and `error` says
why. Text mode prints the same as readable lines.

### Exit codes

| Code | Meaning |
| --- | --- |
| 0 | done |
| 10 | the turn waits for an approval or an answer |
| 1 | failed: an error, or a turn that failed, was cancelled or ended without an answer |
| 2 | wrong call (the usage text follows), or the model is not configured |
| 3 | the data directory is in use by another process |
| 4 | not found: session, agent or interruption |

The data directory is one process's at a time. `mc` takes all of its locks
before a command starts, so a command never fails halfway.

### A script

```bash
session=$(mc session open --agent assistant)
result=$(mc --json ask "$session" "Deploy the release")
code=$?
while [ $code -eq 10 ]; do
    id=$(echo "$result" | jq -r '.interruptions[0].id')
    result=$(mc --json resume "$session" --approve "$id")
    code=$?
done
echo "$result" | jq -r '.text'
exit $code
```
