---
title: Memory
sidebar_position: 4
---

# Memory

Each agent keeps its own conversation history. How much of that history reaches
the LLM on every call — and what happens when it no longer fits — is decided by
a per-agent **memory strategy**.

## Memory strategies

A memory strategy decides what of the history is sent with a model call. It
works on the request of that one call and never on the session: the session
keeps every message, so nothing is lost and another strategy can be tried on
the same history. Each agent picks one strategy in its `memory` setting.

Memory is a plugin of the session level and of everything built on it. The
loop level has none: a plain loop (`AgentLoopBuilder`) sends the whole
conversation its `TurnJournal` holds with every model call, and the `memory`
setting means nothing there. A conversation that outgrows the model's window
is the program's to shorten.

| Strategy | What it does | Use when |
|----------|--------------|----------|
| **`compact`** | The newest turns that fit, and what is no longer sent is summarised first; the summary travels with every later call. Old tool results are shortened first. | **The default** when an agent sets nothing: the session is the agent's memory. A summary costs a model call only once the history no longer fits. |
| **`window`** | As `compact`, without the summary: what is older is not sent. | Bounded, and never a model call of its own. |
| **`full`** | Every stored message goes to the LLM, as it was said. | Very large context windows; nothing should ever be left out. |
| **`none`** | Only the turn underway reaches the LLM. | The exception: a stateless helper that answers each request on its own, such as a title generator. |

In a sub-agent's session `none` acts as `window`: a sub-agent session that is
continued (`send_to_agent`), steered or followed up is by definition not
stateless — what the sub-agent did there is its task — and agents stored
earlier may still carry `none` from when sub-agents were given it.

### How a history is made to fit

For `compact` and `window` the budget is `maxConversationRatio` of the model's
context window (128,000 tokens are assumed for a model whose window is not
known). Three steps, in this order, each only as far as needed:

1. **Old tool results are shown as a note**,
   `[Tool result removed to save context: N tokens, id=<message id>]`. When,
   the agent chooses with `toolResultPruning`:
   - `when_full` (the default) — only once the history no longer fits:
     starting with the oldest, until it fits. The newest
     `keepRecentToolResults` results are never touched. Nothing is taken from
     the model before it must be; a long session carries its results along.
   - `after_turn` — whether or not the history fits: the turn underway and
     the one before it are left alone; of the results before them, the newest
     `keepRecentToolTokens` tokens stay and what is older becomes a note —
     if that frees at least 20,000 tokens. A long session stays small; the
     model reads a result again when it needs it.
   - `off` — never. Results stay as returned until their turn is left out or
     summarised in step 2.

   What the `skill` tool returned is never a note: it is instructions, not a
   result the agent has dealt with. A result shown as a note once stays that
   note in every later call, whatever is chosen later — a history whose
   beginning changes from call to call costs the provider's prompt cache
   every time. The result itself is still in the session: the agent reads
   it again with `fetch_tool_result`, by the id the note names.
2. **The oldest turns are left out.** Turns are left out whole, so a tool call
   never loses its result, and the turn underway is always sent whole. With
   `compact`, the turns left out are summarised first — together with the
   summary there already is — and half the budget stays for what is sent as
   said.
3. **`maxMessages`** — if set, at most so many messages are sent, again
   counted in whole turns.

The summary of a `compact` agent is kept with the session, in its metadata
(`SessionSummaryStore`): it lasts as long as the session and is deleted with
it. It reaches the model as a section *Earlier conversation (summarized)* at
the end of the instructions, or — `summaryPlacement: user_message` — as a
message of the user's ahead of the rest of the history. The model that writes
it is the one named by `mindconnect.agent.stateless.llm-config-name`; without
that setting, the agent's own. It needs nothing else configured.

A summary is asked for only in a round whose history no longer fits its
share, and only of what has to go: at most a budget's worth of the newest of
it, measured against the window of the model that writes the summary — a
history that grew under another strategy is more than the summarising model
reads, and what is older still is left out as `window` leaves it. If the
summary call fails, comes back cut off (the output limit, or a cancel of the
turn) or empty, nothing is kept and the turn goes on: that round leaves out
what does not fit as `window` does, logs a warning, and a later round
summarises. The summary
is asked for only for a round of the turn: a title, a review or the summary
itself is never fitted nor summarised, so nothing recurses.

What a session would send right now is visible through the `/memory` endpoint
and in the admin UI's working-memory view: the instructions, the summary, and
every message with whether it is sent and whether it is shortened.

## Configuring the strategy

The setting is the `memory` object in the agent's metadata. Three ways to set
it:

- **Admin UI** — the agent edit form has a *Memory (JSON)* field, filled
  with the setting the agent carries and blank for an agent that carries
  none. Blank means no setting of its own: the agent runs with the default,
  and saving the form untouched stores nothing. Emptying the field removes
  the stored setting. Invalid JSON and a strategy there is none of are
  rejected on save. The agent detail page
  shows the active strategy at a glance.
- **Agent JSON file** — `definition.metadata.memory` in the stored shape, or
  the `memoryConfig` object of the flat shape (see
  [below](#memoryconfig-in-agent-files-of-the-flat-shape)), in
  [`agent-definitions/*.json`](./agent-json.md).
- **Nothing** — an agent without a setting runs with `compact` in its default
  settings.

## Setting reference

```json
{
  "strategy": "compact",
  "maxConversationRatio": 0.8,
  "maxMessages": 20,
  "toolResultPruning": "when_full",
  "keepRecentToolResults": 3,
  "keepRecentToolTokens": 40000,
  "summaryPlacement": "system_prompt"
}
```

| Field | Default | Meaning |
|-------|---------|---------|
| `strategy` | `compact` | `none`, `full`, `window` or `compact`. |
| `maxConversationRatio` | `0.8` | Share of the model's context window the history may take. A share, not tokens: the same agent keeps working when it is given a model with another window. |
| `maxMessages` | no limit | At most so many messages are sent, counted in whole turns. |
| `toolResultPruning` | `when_full` | When an old tool result is shown as a note: `when_full`, `after_turn` or `off`. |
| `keepRecentToolResults` | `3` | `when_full`: the newest tool results are never shortened. |
| `keepRecentToolTokens` | `40000` | `after_turn`: so many tokens of the newest tool results stay as returned. |
| `summaryPlacement` | `system_prompt` | Where the summary of `compact` goes: `system_prompt` or `user_message`. |

`full` and `none` read none of the other fields. A key that is none of
these is refused when the agent form is saved.

### `memoryConfig` in agent files of the flat shape

An agent file in the flat shape names its strategy by `kind`. It is read as
follows:

| `kind` | Becomes |
|--------|---------|
| `full` | `full` |
| `none` | `none` |
| `windowed` | `window` with `maxMessages` = `windowSize` (20 if absent) |
| `summarizing_window` | `compact` if `autoSummarize` is `true`, else `window`; `maxConversationRatio` and `summaryPlacement` are taken over |
| `auto_compact` | `compact`; `compactAtRatio` becomes `maxConversationRatio`, `summaryPlacement` is taken over |

A `toolResultEviction` object, whatever its thresholds, becomes
`toolResultPruning: after_turn`. Every other field of the flat shape —
`compressToolResults`, `maxMessageRatio`, `maxHistoryFetch` and the
thresholds beside them — is not read.

## How a plugin changes what the model is sent

Memory is a plugin like any other (`MemoryPlugin`): it changes the request of
a model call in the `SessionHook.MODEL_CALL` hook. That hook is the
extension point for whatever else has to shape the request — a plugin
registers `registry.before(SessionHook.MODEL_CALL, …)` and returns the call
with another prompt — the loop's `LlmPrompt`: model settings, instructions,
tools, history (see
[Changing what the model reads](./guards-and-hooks.md#changing-what-the-model-reads)). The summary memory asks
for goes through the same hook, with `ModelCall.purpose()` `memory`, so a hook
that keeps personal data from the model keeps it from the summary too; memory
itself, the tool-result pages and the attachments leave every call alone that is
not a round of the turn (`ModelCall.TURN`). The working-memory view
in the Admin UI counts tokens with the same counter memory uses. It makes no
model call, so it does not run that hook: a plugin that adds to a message on
its way to the model — the note the attachments put ahead of the user's text —
also contributes a `MessageAsSent`, and the view shows the message with it.

## What the Compact button does

The session view's *Compact* action (and `POST /api/sessions/{id}/compress`)
asks memory to summarise now:

| Strategy | Compact button |
|----------|----------------|
| `compact` | Summarises everything before the last turn, together with the summary there already is. The last turn stays as said. |
| `window`, `full`, `none` | **Nothing** — these strategies keep no summary. |

## Related: how much of a tool result the model reads

Independent of the memory strategy, the model is shown a tool result one page
at a time. A result longer than the page ends with

`… [showing characters 0-30000 of 184211. Read on with fetch_tool_result: id=<message id>, offset=30000]`

and the model reads on with `fetch_tool_result` (`id`, `offset`, optional
`limit`; one page per call, the last line names the next offset). Every agent
that has tools is offered that tool. Nothing is lost: the session keeps the
result whole, and the chat shows all of it.

The page is **`maxResultChars`**, 30,000 characters unless set:

- for the agent — `definition.metadata.maxResultChars`, agent form: *Max tool
  result chars*;
- for one tool of the agent — `maxResultChars` on the tool reference, tool
  form: *Max result chars*; it takes the place of the agent's.

There is no cap on the result itself: what a tool returns is kept as it is,
and reading on reaches all of it. The chat draws the first 10,000 characters of a
result on its tool card and, for a longer one, a *Download the full result*
link that hands out the whole of it as a text file — to the chat's owner
only.
