---
title: Prompt renderer
sidebar_position: 5
---

# Prompt renderer

An agent's `instructions` (formerly `systemPrompt`) are a **template**, not a fixed string. Before each
turn the runtime renders them against a live context — the date, the agent's name,
its tools, the current todo list — so the same definition produces a prompt tailored to the moment.

## Templating with Pebble

The `PromptRenderer` that ships uses [Pebble](https://pebbletemplates.io/) (a
Jinja2-style engine): `PebblePromptRenderer` in `mc-agent-loop-pebble`, which
`mc-agent-starter-bundle` and `mc` bring. A builder without that module reads the
instructions as they are written, unless it is given `promptRenderer(new PebblePromptRenderer())`.
Three constructs cover almost everything:

```text
{{ current_date }}                      # insert a variable
{% if todo_list_md %} … {% endif %}     # conditional block
{% for item in items %} … {% endfor %}  # loop
```

A plain prompt with no `{{ }}` or `{% %}` passes through unchanged. If a template fails to render, the runtime returns
the original string rather than crashing the turn.

For example:

```text
Today is {{ current_date }}.

{% if todo_list_md %}
Your current plan:
{{ todo_list_md | raw }}
{% endif %}
```

## Where the variables come from

Variables are contributed by **`PromptVariableProvider`**s. Each one returns
a map of entries for the agent and the session at hand; a
[plugin](./plugins.md) contributes one to the runtime, so
adding a new variable means adding a provider — no change to existing code.

What ships:

| Contributed by | Variables |
|----------------|-----------|
| the session core, always | `agent_name`, `user_id` (`null` for a session nobody owns), `session_id`; `tools`, a list of `name` and `description` |
| `DateTimePlugin` | `current_date`, `current_datetime`, `current_time`, `time_zone` — the date and time in the [user's time zone](#the-users-time-zone), `current_datetime` as a UTC instant |
| `TodoPlugin` | `todos`, `todo_list_md` |

Use `snake_case` keys, prefer simple types (strings, numbers, lists, maps), and
put `null` for absent values so `{% if x %}` blocks behave intuitively.

## Sections the runtime appends

After the agent's template and the memory strategy's addendum, the runtime
appends sections of its own. They are rendered fresh on every round, so a
change shows up on the next turn without touching the agent.

| Section | When | What it says |
|---------|------|--------------|
| `## Working directory` | the session has one, or has additional directories | Where relative paths resolve, where `bash` runs, which further directories may be reached by absolute path |
| `## User instructions` | the user's instructions directory holds one of the files below | The user's standing instructions, verbatim |
| `## Project instructions` | the working directory holds one of them | The project's own instructions, verbatim |
| `## Skills` | the agent has [skills](./skills.md) switched on and there are any | One line per skill — name and description — and that the `skill` tool loads the rest |
| `## Attached files` | files are attached to the chat | Their names, kinds and on-disk paths, and how to search them |
| `## Date and time` | always, last | The date in the user's zone with the zone and its offset (to the day, so the system prompt stays cacheable; the time is `get_current_datetime`) — *Today is Thursday, 24 September 2026 (Europe/Zurich, UTC+02:00).* — and that a time without an offset is a time in that zone |

The skills section is the one that deliberately says less than it knows: the
instructions stay out until the model asks for a skill by name, which is what
makes a long skill cheap to have.

### Instruction files

Standing instructions are written once in a file instead of in every
message. They are read from two places:

- **the user's**, in the directory named by
  `mindconnect.agent.instructions.user-dir`. Holds in every project.
- **the project's**, in the session's working directory. Holds while the
  session works there, and comes after the user's in the prompt, so the more
  specific one has the last word.

In both places the first of these file names that exists is read:

1. **`AGENTS.md`** — an open specification since 2025, stewarded by the Linux
   Foundation's Agentic AI Foundation and read by a couple of dozen coding
   tools. A repository that already has one needs nothing new here.
2. **`PROMPT.md`** — for a project that wants a file of its own.
3. **`CLAUDE.md`** — so a repository set up for Claude Code is not left silent.

Only one of them is read per place, not all three: a repository carrying two
usually says the same thing twice. For the project, only the working directory
itself is searched, not its parents — that directory is the one the user picked
with the chat's folder button, so reading from it is something they asked for.
Content beyond 20,000 characters is cut, with a line saying so.

#### One directory, or one per user

`mindconnect.agent.instructions.user-dir` decides which. Unset it means
`~/.mindconnect`, beside what the launcher keeps there, which is what a
desktop wants: one person, one home.

A server runs as a single service account, so that same path would be one
file for everybody. Put `{user}` in the value and each user gets a directory
of their own:

```yaml
mindconnect:
  agent:
    instructions:
      user-dir: /srv/mindconnect/users/{user}
```

The user id fills the placeholder the same way it does in
`mindconnect.users.home`, so both can point at the same directory: an id of
letters, digits, `.`, `-` and `_` that does not start with a dot is used as it
is; any other id is reduced to those characters and gets `+` and a short hash
of the id appended (`alice@example.com` → `alice_example.com+…`). An id can
therefore never climb out of its directory or land in another user's. A
leading `~` stands for the service account's home.
`off` as the value drops the user scope, leaving only the project's file.

## Adding your own variable

Contribute a provider and your variable is available to every agent's prompt:

```java
public final class GreetingPlugin implements Plugin {
    @Override
    public String name() {
        return "greeting";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(PromptVariableProvider.class,
                (agent, session) -> Map.of("greeting", "Welcome back"));
    }
}
```

Hand the plugin to the builder, or define it as a bean in a Spring Boot
application.

```text
{{ greeting }}, {{ agent_name }}.
```

## Ad-hoc variables

Some call sites add variables for a single render — a response reviewer's
prompt receives the user's message, the agent's draft answer and the messages
before it as `user_message`, `agent_response` and `last_messages`. They
override any value a provider produced for the same key.

## The user's time zone

A server usually runs in UTC; its users do not. Every time the runtime shows
the model — the `## Date and time` section, `current_date` and
`current_time`, the times the Office tools list — is in the zone of the user
the turn runs for, and every time the model writes without an offset
(`2026-09-25T16:16` in `calendar_create`, `2026-09-01` as `since` in
`mail_list`) is read in that same zone. So "the train at 16:16" is 16:16 where
the user is, whatever `TZ` the server has.

Where the zone comes from:

1. what the user chose on their profile page (**Account → Time zone**);
2. else what their browser reported the first time it was seen — the Admin UI
   sends `Intl.DateTimeFormat().resolvedOptions().timeZone` along, and it is
   stored once, never over a choice;
3. else `mindconnect.time-zone` (`MC_TIME_ZONE`), the installation's default;
4. else the JVM's zone.

It is a `UserTimeZone` port in `mc-agent-tool-api` — `ZoneId zoneOf(UserId)` —
which the Admin UI and the agent server fill from the user records. An
embedding provides a `UserTimeZone` (and, for a test, a `Clock`) to the registry, which
`DateTimePlugin` takes in place of its defaults; without one, the JVM's zone applies.
The section's last sentence, that the time of day is `get_current_datetime`'s to tell, is written
only for an agent that has that tool. A tool reaches it with
`UserTimeZone.of(env)` in `bind` and asks it per call with the scope's user — see
[Tools](./tools.md).

The section changes once a day and comes last: everything before it stays
the same from one round to the next.
