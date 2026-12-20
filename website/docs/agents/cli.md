---
title: CLI client
sidebar_position: 7
---

# CLI client

`mc-agent-cli` is a terminal chat client for the agents. It runs **locally** —
the agent runtime is embedded in the CLI process, so you don't need a separate
server.

## Run it

```bash
mvn -f agents/platform/spring/mc-agent-cli/pom.xml spring-boot:run
```

Without a checkout, take a released version's runnable jar. It is an asset of the version's GitHub
release (with a `.sha256` beside it), not an artifact on Maven Central:

```bash
curl -LO https://github.com/mindconnect-ai/mindconnect/releases/download/v<version>/mc-agent-cli-<version>-exec.jar
java -jar mc-agent-cli-<version>-exec.jar
```

On start it lets you pick an agent, and resumes or starts a session. It
remembers where you were (agent and session) and jumps straight back in on the
next start.

In a terminal the CLI takes the whole screen: a header with the agent, the
session and its working directory, the conversation, and at the bottom a status
row, the input row and a row naming the keys that work now. The screen the
terminal showed before comes back when the CLI ends, so the conversation is read
again with `/history`, not by scrolling the terminal. The agents and the sessions
are lists: the arrow keys move the mark, Enter opens, Esc goes back; in the list
of sessions `d` deletes the marked one after a `y`. With its input piped in, the
lists are numbered from 1 and take the number, `/delete <n>` or `/back`.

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

## Using the CLI

Once you're in a session, just type a message and press Enter to send it to the
current agent. Everything starting with `/` is a command.

### Conversation

| Command | What it does |
|---------|--------------|
| `<message>` | Send a message to the current agent |
| `/cancel` | End the turn that waits for an approval or an answer |
| `/history` | Show the conversation (chat messages only) |
| `/history <n>` | Show only the last `<n>` chat pairs |
| `/memory` | Show full context: system prompt + current window + token usage |
| `/compress` | Summarise everything before the last turn — for an agent whose [memory](./memory.md) keeps a summary |

When a tool needs an approval or the agent asks you something — in the session
or in a sub-agent's session beneath it, one in the background too — the turn
waits and the CLI asks at the prompt. For `file_write` and `file_edit` it shows
what the call would change, as a coloured diff of the file as it is against the
file as the call would leave it (a new file all added, at most 60 lines);
other tools show the arguments they run with. `y` allows the call once, `a` allows the
tool for the rest of the session, `n` denies it, and a sentence instead —
"name the file y.txt instead" — denies it and is said to the agent that asked,
which reads it right after the denial; a question takes a line of text; then
Enter. A bare Enter leaves it open: an empty line at `You:`, or
opening the session again, shows what is still open. A message typed while the
turn waits is sent once everything is answered: the CLI asks again first, and
does not send it when something is left open. `/cancel` ends the turn that
waits without an answer.

While a turn runs, an input line stays under its output, with what the turn
does now — asking the model, the tools that run — just above it. Esc or Ctrl+C
cancels the turn. A line entered there is said into the running turn: it is
taken up once the step under way is done, before the model is asked again, and
shows as `> …` where it entered; a line entered when the turn has just ended
is sent as the session's next message. A message the turn accepted and did not take
up — it ended or was cancelled first — becomes the session's next turn, and the
CLI shows that turn as well: it stays with the session until it rests or asks
something. What is typed and not entered when the turn
stops is kept at the next `You:` prompt. At a prompt, Ctrl+C or Ctrl+D leaves
the CLI as `/quit` does. With its input piped in instead of a terminal, the CLI
reads nothing while a turn runs, and the answer comes line by line.

A tool call that has ended stays in the conversation as a line with the call and,
under it, the first line of what came back and how many lines follow; `/tool-calls`
shows the whole result. In a terminal the agent's markdown is shown by style instead
of by its marks: headings, bold and italic, inline code and code blocks, lists,
quotes and links; a table stays as written. With its output piped, the text stays as
the model wrote it.

The arrow keys and PgUp / PgDn scroll the conversation; Ctrl+P and Ctrl+N bring
back lines entered before. A `/` at the start of the line lists the commands
above it, each with what it does, and typing on narrows the list; the arrow keys
move the mark, Tab or Enter takes the marked command, Esc closes the list.

### Tools & inspection

| Command | What it does |
|---------|--------------|
| `/tools` | List the tools available to this agent |
| `/mcp` | List the MCP servers of `mcp.json` and the tools they offer ([MCP servers](#mcp-servers)) |
| `/mcp trust` | Use the servers of the project's `.mindconnect/mcp.json` as it is now ([a project's servers](#a-projects-servers)) |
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

The messages of a turn that waits for an answer cannot be deleted before the
turn has ended.

### Sessions & navigation

| Command | What it does |
|---------|--------------|
| `/new` | Start a new session (keep the same agent) — it works in the directory the CLI was launched in |
| `/model` | List the LLM configs; the session's own is marked |
| `/model <name>` | Switch this session to that LLM config, from its next turn on. The agent and the other sessions keep theirs; the model every new session starts with stays the agent's, or `model` in `settings.json` for an agent that names none |
| `/cd <dir>` | Change the session's working directory (`~` and relative paths allowed; `/cd` alone clears it). The file tools and `bash` work there from the next message on, and the model is told |
| `/add-dir <dir>` | Let the tools reach one more directory by absolute path, beside the working directory |
| `/dirs` | Show the session's working and additional directories |
| `/sessions` | List and switch to another session |
| `/back` | Return to agent selection |
| `/help` | Show the command help |
| `/quit` (or `/exit`) | Exit the CLI |

## Where data lives

The CLI and [`mc`](#mc-the-runtime-as-a-shell-command) work on the same data:
`~/.mindconnect/data` (`$MC_HOME/data` when `MC_HOME` is set), namespace
`local`, user `local`. Sessions, stored agents, LLM configs, traces and the
turns' task queue (`mindconnect.task-queue.persistence=file`) are kept on files there,
so a session opened in one is listed and continued in the other, and a turn
that waits for an approval outlives the process. Below the data directory each
namespace has a folder of its own (`local/`), beside `system/` (users and
namespaces) and `task-queue/`.

| Property | Default | What it is |
|----------|---------|------------|
| `mindconnect.data.base-dir` | `${MC_HOME:~/.mindconnect}/data` | where the data lives |
| `mindconnect.user.id` | `local` | whose sessions the CLI lists and opens |
| `mindconnect.namespace` | `local` (`MC_NAMESPACE`) | the folder below the data directory |
| `mindconnect.task-queue.persistence` | `file` | where the turns' tasks are kept |

The files around a session are read as by `mc` ([the home](#the-home)): the
home's `AGENTS.md`, `skills/`, `agents/` and `settings.json`, and those of the
session's working directory, `AGENTS.md`, `.mindconnect/skills`,
`.mindconnect/agents` and `.mindconnect/settings.json`. An `allow` rule does not
loosen a tool the agent's binding marks as needing approval.

The data directory is one process's at a time: while the CLI runs, `mc` (or
the Admin UI on the same directory) waits or stops with a message saying so.

The CLI's log is written beside the data, to `~/.mindconnect/logs` (`$MC_HOME/logs`):
`agent-cli.log`, and `agent-cli-llm-trace.log` with every model request and tool call. The terminal
shows the chat only; a failure that ends the CLI is printed there in one line, with its details in
the log.

:::note Data of an earlier CLI
The CLI used to keep its data in `./data` of the directory it was started in,
as user `mcuser`. That data is left where it is — nothing is moved, merged or
deleted. When the CLI finds it, it prints one line saying where it is; to work
with it, start the CLI with
`--mindconnect.data.base-dir=<that directory> --mindconnect.user.id=mcuser`.
:::

## Hooks

Shell commands in the home's `settings.json` run before and after tool calls, for
a check that must not be skipped or a formatter after every edit
([hooks](./coding-harness.md#hooks)):

```json
{"hooks": {"postToolUse": [{"tool": "file_*", "command": "npx prettier --write ."}]}}
```

## Images

A message that names an image file sends the image with it: `What is wrong in
shots/error.png?` attaches `shots/error.png`. The path may be absolute, start
with `~/` or be meant from the session's working directory, and may stand in
quotes or have its spaces escaped, as a terminal types a file dropped into it.
png, jpg, gif and webp up to 10 MB are sent; the CLI names each image it attached
under the message. Whether the image is understood is up to the model of the
session.

Ctrl+V puts the image in the system's clipboard into the line, as a file the
message then sends: a screenshot goes to the agent without being saved first.
The CLI asks the system for it with AppleScript on macOS, PowerShell on Windows,
and `wl-paste` or `xclip` on Linux, one of which has to be installed there.

## Prompt files

A message you send again and again can be kept as a file and sent by its name:
`commands/review.md` in the home (`~/.mindconnect/commands`, `$MC_HOME/commands`)
is typed as `/review`, and so is `.mindconnect/commands/review.md` in the
session's working directory; of two files with one name the project's is sent.
What is typed after the name takes the place of `$ARGUMENTS` in the file, or
follows the text of a file without it. A `description` in the file's header is
the line the `/` list shows beside the name:

```markdown
---
description: Review a change for bugs
---
Review $ARGUMENTS. List bugs first, each with file and line, then what to simplify.
```

A command of the CLI wins over a prompt file of its name.

## MCP servers

The CLI starts the MCP servers named in `mcp.json` in its home
(`~/.mindconnect/mcp.json`, `$MC_HOME/mcp.json`), in the format other harnesses
use:

```json
{
  "mcpServers": {
    "fs": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-filesystem", "/home/ada/src/shop"]
    },
    "github": {
      "url": "https://api.githubcopilot.com/mcp/",
      "headers": {"Authorization": "Bearer ${GITHUB_TOKEN}"}
    }
  }
}
```

A server has either a `command` (with `args` and `env`), which the CLI starts
as a process, or a `url` (with `headers`); a `url` is `https`, or `http` on
`localhost`. `${NAME}` in a value is replaced by the environment variable of
that name when the CLI starts; an unset variable stops that server with a line
saying so. The name of a server is its id and the prefix of its tools: the
tools of `fs` are `fs_read_text_file`, `fs_list_directory` and so on. A name is
1 to 32 letters, digits, `_` or `-`.

The file is read at the start and before every turn. A server removed from the
file is removed from the CLI's data then; a server of the same name registered
another way (in the Admin UI on the same data) is left alone and named in a
line. A process gets a trimmed environment (`PATH`, `HOME`, the locale and the
proxy variables); anything else it needs goes into its `env`, for example
`"env": {"NODE_EXTRA_CA_CERTS": "${NODE_EXTRA_CA_CERTS}"}`.

The tools of every server of the file are offered to the agent, and each asks
before it runs. `/mcp` lists the servers and the tools each offers, or the
reason it does not answer. The CLI sets `mindconnect.mcp.allow-process=true`,
because the servers of `mcp.json` are the user's own choice; the server
starter leaves it off.

### A project's servers

A project may bring servers of its own in `.mindconnect/mcp.json`, in the same
format. They are tools of the sessions that work in that project, beside the
home's, and of no other session. Such a file starts programs on your machine,
so one that came with a repository is not used until you have read it and typed
`/mcp trust` in a session of the project; the first turn there says that the
file waits. The trust is kept in `mcp-projects.json` in the home and holds for
the file as it is: a file that changes — after a `git pull`, say — waits again.
A project's server of a name the home's `mcp.json` has is not loaded.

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
JVM options from `MC_JAVA_OPTS`. `mc` is built from a checkout: its jar is neither on
Maven Central nor an asset of the GitHub release.

### The home

`--home DIR`, else `$MC_HOME`, else `~/.mindconnect`. It holds the user's
`AGENTS.md`, `skills/`, `agents/`, `settings.json` (permission rules, "always"
approvals, the default `model`), `llm-configs/` and the data under `data/`
(namespace `local`, user `local`). A session also reads the files of its
working directory: `AGENTS.md`, `.mindconnect/skills`, `.mindconnect/agents`
and `.mindconnect/settings.json`. `file_write`, `file_edit`, `bash` and every
other tool that changes something ask first unless a permission rule allows
them. An approval waits seven days for an answer, then the call is rejected as
by a user; `MC_APPROVAL_TIME_LIMIT` sets another limit (`12h`, `30d`; `-1s` for none).

The built-in agent `assistant`, used when `session open` names none, has the
tools of a coding harness: `file_read`, `file_write`, `file_edit`, `file_list`,
`grep`, `glob`, `bash` and `ask_user`. It is offered `run_agent` (and the other
sub-agent tools) once the project or the home keeps an agent to hand a task to,
and `skill` once there is a skill to load.

A session keeps a stored agent as it was when `session open` found it: an edit
of the stored agent later does not reach the session. An agent file (`<dir>/.mindconnect/agents/NAME.md` in the session's working
directory, or `<home>/agents/NAME.md`) is read again before the turn, so an
edit between two calls holds from the next `ask` on; the built-in `assistant`
runs as the installed `mc` defines it. A file that is gone or cannot be read
leaves the session on the definition it last ran on. A turn that waits keeps
the agent it started with when `resume` answers it.

The models are the `llm-configs/*.json` files in the format of the Spring CLI's
seed files (`initial-data/llm-configs`), and beside them the LLM configs stored
in the data directory — the ones the Spring CLI keeps there; a stored config
takes the place of a file's of the same name. Stored agents' instructions are
rendered as Pebble templates, as the Spring apps render them. `${VAR}` placeholders are resolved from
the environment when the model is called. The default is the `model` of
`settings.json`, else the first config by file name: the built-in `assistant`
runs on it, and so does an agent file without a `model` line. Without configs the model
is OpenAI's `gpt-6-luna` with the key from `OPENAI_API_KEY`. `ask` and `resume`
check that the default config's key is set before a turn starts, and exit with
2 if it is not.

The prices are the `llm-prices/*.json` files, each one `LlmPrice` in the form
the Admin UI's file store keeps it (`id`, `configName`, `model`, `validFrom`,
`currency`, `inputPerMillion`, `outputPerMillion`, optionally
`cachedInputPerMillion`). `session show` prices a session's usage with them,
cached input at the cached rate where a price has one; without them its cost is
unknown. `mc` ships no prices. For the built-in config, whose name is its model,
`<home>/llm-prices/gpt-6-luna-2026.json` with OpenAI's Standard rates in USD per
million tokens reads:

```json
{
  "id": "gpt-6-luna-2026",
  "configName": "gpt-6-luna",
  "model": "gpt-6-luna",
  "validFrom": "2026-01-01",
  "currency": "USD",
  "inputPerMillion": 0.10,
  "outputPerMillion": 0.50,
  "cachedInputPerMillion": 0.01
}
```

### Commands

| Command | What it does |
| --- | --- |
| `mc session open [--agent NAME] [--dir DIR]` | opens a session and prints its id; `--dir` defaults to the current directory; the agent is looked for in `<dir>/.mindconnect/agents/NAME.md`, `<home>/agents/NAME.md`, the stored agents, then the built-in `assistant` (the default) |
| `mc session list [--children ID]` | the sessions, newest first; with `--children` the sessions directly under that one (its sub-agents' sessions and its forks taken as children), oldest first |
| `mc session show <id> [--messages]` | one session and the sessions directly under it (id, status, agent), with its messages if asked; a tool call names its tool and arguments, a dispatch and a result the call id and tool. It prints what the session's model calls used, alone and with its child sessions, and what the latter cost at the home's prices (`cost: unknown` and the models without a price where there is none); `--json` adds `usage` with `usage`, `usageIncludingChildSessions`, `cost` (per currency) and `unpriced` |
| `mc session fork <id> [--child]` | a new session with everything said so far; prints its id |
| `mc session rename <id> <title>` | gives a session a title |
| `mc session delete <id>` | deletes a session and the sessions under it |
| `mc ask <session> "text"` | runs a turn until it has ended or waits, then until the session tree rests (see below); text mode streams the answers |
| `mc resume <session> --approve ID [--always] \| --reject ID "why" \| --answer ID "text"` | answers what waits in the session or a session under it (repeatable; the answers to one turn go to it together) and runs on, as `ask`; an id nothing waits under is exit 4, an answer of the wrong kind — `--answer` to an approval, `--approve` to a question — exit 2, and either delivers nothing; an answer another one came before is named on stderr once the work rests, with exit 4 |
| `mc pending <session>` | what waits for an answer, sub-agents' sessions included, with `--json` as `{"sessionId", "interruptions"}`; exit code 10 when something waits, 0 when nothing does |
| `mc cancel <session>` | ends the session's unfinished turn, with the sub-agent turns under it: it is `cancelled` when the call returns |
| `mc agent list [--dir DIR]`, `mc agent show <name> [--dir DIR]` | the agents a session opened in `DIR` (default: the current directory) can run on, looked up where `session open --agent` looks: `project`, `home`, `stored`, `built-in`, each with its source; on a name clash the first is the one `session open` takes and `list` marks the others `shadowed`; `show` shows the one `session open` takes |
| `mc help` | the usage text |

Global options: `--home DIR`, `--json` (one JSON object instead of lines),
`--wait SECONDS` (wait for a data directory another process holds) and
`--background-wait SECONDS` (how long `ask` and `resume` wait for the session
tree once their turn has stopped; default: no limit). An `ask` in
a session whose turn waits for an answer is refused with exit 2: answer it with
`resume` or end it with `cancel` first.

### What `ask` and `resume` wait for

A turn may leave work running when it stops: a sub-agent started in the
background works on, and its report opens a further turn of the session. Since
that work runs in the process of the call, `ask` and `resume` first wait until
their turn has ended or waits for an answer, and then until the session tree
rests: nothing in the session or a session under it works any more, or what is
left waits for an answer. The session's turns that ran meanwhile are reported
too, in order, so the result says what the agent said last; text mode streams
each turn's answer on a line of its own.

With `--background-wait SECONDS` the second wait ends after that time; the call
then ends with status `busy` and exit 11. What still works is handed back to the
data directory as the process ends, and goes on when `mc` runs next: the next
`ask` or `resume` on the session runs it and waits for it as above. Only `ask`
and `resume` run work: every other command (`pending`, `session show`,
`session list`, `agent list`, `cancel`, …) leaves it queued and makes no model
call.

### The result of `ask` and `resume`

```json
{"sessionId": "...", "turnId": "...", "status": "needs_approval", "text": "Started.",
 "interruptions": [{"id": "call_1", "kind": "tool_approval", "toolName": "bash",
                    "details": {"arguments": {"command": "make deploy"}, "forSession": true},
                    "sessionId": "...", "turnId": "..."}],
 "usage": {"inputTokens": 1234, "outputTokens": 56, "cachedInputTokens": 0, "reasoningTokens": 0},
 "error": null, "errorKind": null,
 "turns": [{"turnId": "...", "status": "done", "text": "Started.",
            "usage": {"inputTokens": 1234, "outputTokens": 56, "cachedInputTokens": 0, "reasoningTokens": 0},
            "error": null, "errorKind": null}]}
```

The fields speak for the whole call. `status` is the session tree's:
`needs_approval` or `needs_input` when nothing in it works any more and
something waits (`interruptions` lists it, also when a sub-agent's session asks —
`sessionId` names that session, and `resume` on the session you asked in answers
it), `busy` when `--background-wait` passed while something still worked —
`interruptions` then lists what is asked already —, else the last turn's: `done`,
`failed` or `cancelled`. `turnId` is the turn the call started or answered, `text` and
`error` are the last turn's, `usage` is what the turns' model calls cost
together (counted from their messages, so a turn that waits reports what it has
cost so far; a sub-agent's calls are in its own session). `turns` holds each
turn of the session that ran in the call, in order, with its own `status`,
`text`, `usage`, `error` and `errorKind`. A turn that ends without an answer (the
output limit) is `failed`, and `error` says why; one that reaches its round cap
answers in a last model call without tools and completes. A turn that failed also says what
kind of failure it was in `errorKind`: `rate_limited` (the provider's rate
limit; trying later may succeed), `model_unavailable` (the provider cannot serve
for now), `model_not_configured` (the agent names a model no config is called)
or `other` (anything else); it is `null` for a turn that did not fail. Text mode prints the same
as readable lines (`error kind: rate_limited`).

### Exit codes

| Code | Meaning |
| --- | --- |
| 0 | done |
| 10 | the turn, or a turn in a session under it, waits for an approval or an answer |
| 11 | the session tree still works when `--background-wait` has passed |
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
