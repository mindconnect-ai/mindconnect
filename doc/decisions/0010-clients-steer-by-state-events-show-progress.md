# 0010: A client steers by the state of a turn; events show progress

Status: accepted · 2026-12-19

## Context
A turn's stop is told as an event (`Waiting`, with the turns it stopped in
`stoppedTurns`), and one stand-still can be told twice: two calls that end at
once both see the turn waiting. Clients that let the event decide —
the prompt comes back, the question is shown, the response ends — show a
question already answered, or end early. Clients that read the state on each
event do not. OpenAI's background responses and Anthropic's managed agents
work the second way: a status read from the source, a cursor to come back.

## Decision
- Whether a turn runs, waits or has ended, and what it asks, is read from the
  state: `run`/`resume`, `awaitStandstill`, `findTurn`, `getOpenInterruptions`.
- Events and deltas show progress and are a cue to look again; nothing
  is decided on an event's payload. A client stays right when an event comes
  twice, late or not at all, and tells questions apart by their id.
- A turn's end event (`Done`, `Failed`, `Cancelled`) is told exactly once and
  may mark that the display has caught up with the turn.
- A client that joins late reads the state, then follows the stream from a
  cursor (`replay` after a `seq`); the message being written is display only
  and is replaced by the whole message.
- An answer is a command (`submitResume`) on the stream the client already
  follows, never a new listener set up for it.

## Consequences
CLI, admin UI, REST, voice and the protocol backend follow the same rules;
each moves to them in a change of its own, with a test that makes a stop told
twice first. The engine stays as it is. Removing `Waiting` and `stoppedTurns`,
or telling a status with the open question ids in the stream, is decided apart
once no client steers by them.
