---
title: Streaming and listening
description: Show a turn while it runs — the answer piece by piece, every tool call, what it waits for — hear a whole session, and wait until the work is done.
---

# Streaming and listening

Demo: `StreamingDemo` in `agents/demo/mc-agent-session-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

`session.ask(…)` waits for the answer. A program that shows the turn as it goes takes
`session.submit(request, listener)`, which returns at once; the `TurnListener` hears each piece the
model writes (`onDelta`), each whole step (`onEvent`) and the end (`onEnded`, with the turn and what it
cost). From `StreamingDemo`:

```java
CompletableFuture<Turn> over = new CompletableFuture<>();
session.submit(SessionTurnRequest.text(question), new TurnListener() {
    @Override
    public void onEvent(TurnEvent event) {
        // The whole steps come here: a tool call, its result, the complete message.
    }

    @Override
    public void onDelta(TurnDelta delta) {
        if (delta.kind() == TurnDelta.Kind.TEXT) {
            System.out.print(delta.text());
        }
    }

    @Override
    public void onEnded(Turn turn) {
        over.complete(turn);
    }
});
Turn turn = over.join();
Usage usage = turn.outcome().map(TurnOutcome::usage).orElse(Usage.ZERO);
System.out.printf("%n[%s, %d tokens in, %d out]%n", turn.status(), usage.inputTokens(), usage.outputTokens());
```

A program that answers later, or that says more than text, takes
`session.run(SessionTurnRequest)` (by id `turnService().run(TurnRequest)`): it waits until the turn stands still — completed, failed,
cancelled, or waiting for an answer with nothing of it working any more, so that it lists all it
asks — and returns the `Turn` as it stands then. What it asks is in `turn.interruptions()`, and
`session.resume(List.of(InterruptionAnswer.approve(id)))` answers and waits again, see
[Approvals and questions](./approvals.md#tools-that-need-an-approval). `Turn.outcome()` and
`Turn.failure()` are `Optional`s: the outcome is there once the turn came to one, the
failure only for a turn that failed. With `submit`, the listener's `onWaiting(turn)` is told each time
the turn stands still with what it asks, and `session.submitResume(answers)` sets it going again
(`ApprovalDemo`).

The `TurnListener` hears the turn to its end, through every wait for an answer, so
`submitResume` takes none; only `onEvent` has to be written. A listener for a whole session,
whichever turn runs in it, goes to `session.listen(listener)` (by id
`sessionService().listen(sessionId, listener)`). Who hears
what, and what the events are: [Listening](#listening).

`run` waits for its own turn. A program whose sub-agents work in the background waits
for the whole session tree with `session.awaitIdle(timeout)`
([Waiting until the work is done](#waiting-until-the-work-is-done)). Below, `session` is a
`SessionHandle`, and `turnService` and `sessionService` are the runtime's two services, by id, for
hosts.

## Waiting until the work is done

A program whose sub-agents work in the background waits for the whole session tree instead of polling:

```java
SessionStatus status;
while ((status = turnService.awaitIdle(sessionId, Duration.ofMinutes(5))).needsAnswer()) {
    turnService.submitResume(sessionId, turnService.getOpenInterruptions(sessionId).stream()
            .map(open -> open.toolApproval().isPresent() ? InterruptionAnswer.approve(open.id())
                    : InterruptionAnswer.text(open.id(), "Decide for yourself.")).toList());
}
// IDLE: everything is done — BUSY: the time limit passed first
```

`awaitIdle(sessionId, timeout)` waits for the session and every session beneath
it: it returns `IDLE` once no turn runs or stands in line, no message waits, and no sub-agent in the
background still works or has its answer on the way to the session; `NEEDS_APPROVAL` or
`NEEDS_INPUT` once nothing in the tree works any more and something in it asks, so that
`getOpenInterruptions` lists all it asks then; `BUSY`
when the time limit passed first. `getSessionStatus(sessionId)` says the same without waiting,
`awaitIdle(sessionId)` waits without a time limit; a `SessionListener` is told each change
instead ([the status and its rule](#what-changes-about-a-session)).

One turn is waited for with `turnService.awaitStandstill(turnId)`, which is what `run` and
`resume` do: it returns the turn once it has ended or stands still for an answer — nothing of it
works any more — at once for a turn that stands so already, and with a timeout — `awaitStandstill(turnId, timeout)` — the turn as it runs
when the time limit passed first (`turn.standsStill()` tells the two apart). Both waits ask how
the turns stand, not what they say, so they need no listener and hold on every node of a shared
task queue: a stop made by another process is found within two seconds.
Whether a single turn stands still until someone answers is `turn.waitsForAnswer()` (the loop's
`TurnOutcome.waitsForAnswer()` on its level). Loop and session use the same two words: `WAITING`
for a turn that waits for its tools, `INTERRUPTED` for one that waits for an answer. A session's
turn reads `INTERRUPTED` once nothing of it works any more and a call of it asks; while one call asks
and another still runs it reads `WAITING` and lists the question already.
The wait is woken by the task queue's transitions in this process; where several processes share a
queue (Postgres), it also looks again every two seconds for work that ended elsewhere.

## Listening

Who listens decides what is heard:

| Who listens | With | Hears |
|---|---|---|
| one turn: `turnService.submit(request, listener)`, and for a turn that exists `turnService.listen(turnId, listener)` | `TurnListener` | that turn and the turns under it — the sub-agents it called and waits for, which `ofSubAgent()` marks — to its end, through every wait for an answer; `onWaiting` and `onEnded` for that turn alone. Nothing of another turn of the session; of a sub-agent in the background only `sub_agent_started` and `sub_agent_done` |
| one session: `session.listen(listener)` on a `SessionHandle`, until the returned `Subscription` or the handle is closed; by id `sessionService.listen(sessionId, listener)` | `SessionListener` | every turn of the session and of every session beneath it — its sub-agents' and its forks taken as children — and what changes about those sessions; `onWaiting(turn)` and `onEnded(turn)` for every turn of the tree, also a sub-agent's in the background, which no turn of the session waits for |
| all sessions of a user: `sessionManagement.listen(userId, listener)` | `SessionLifecycleListener` | what changes about the user's sessions that stand under no other; never what a turn says |
| all sessions of the caller's user in its namespace: `ManagementRuntime.listen(listener)`, until the returned `Subscription` or the runtime is closed | `SessionListener` | what changes about those sessions and every turn of each one's tree — events, pieces, waits and end — the sessions opened after the call included |

```java
public interface TurnListener {
    void onEvent(TurnEvent event);             // a whole step: a tool call, its result, a question, a message, the end
    default void onListening(TurnId turnId, Subscription place) { }  // told first: the turn heard, and the place to close early
    default void onDelta(TurnDelta delta) { }  // a piece of a message while the model writes it
    default void onWaiting(Turn turn) { }      // a turn stands still for an answer; again when it stands still anew
    default void onEnded(Turn turn) { }        // a turn is over: completed, failed or cancelled; once per turn
}
public interface SessionLifecycleListener { void onEvent(SessionLifecycleEvent event); }  // opened, renamed, …
public interface SessionListener extends TurnListener, SessionLifecycleListener { }
```

What a listener relies on:

- **A thread of its own.** A listener is told on a thread of its own, in the order things happen.
  `run` does not wait for a session listener and may return before it has heard the turn's last
  events; a program that reads a turn's stream and then its end gets both in order from the
  listener of `submit`. A listener that throws loses that call and costs the turn nothing.
- **Stops come last, and carry the turn.** Every event and piece up to a stop has reached the
  listener before `onWaiting` or `onEnded` for that stop. Both carry the turn as the stop told it — a
  waiting turn with what it asks in `interruptions()` — so the queue forgetting a finished turn
  under its retention does not matter to them. `onEnded` is told once per turn.
- **Standstill.** A turn stands still when nothing of it works any more: it has ended, or every
  call of it — and of the sub-agent turns it waits for — has ended or asks. One call that asks
  while another still runs is no standstill: the question is told as its event at once, and
  `onWaiting` follows with all the turn asks. A session listener is then told `onWaiting` for the
  sub-agent's turn and for every turn above it; the one to answer is the turn without a parent
  (`turn.parentId()`). A sub-agent in the background that asks is no standstill of the turn that
  started it, which runs on: only the session's listener is told, for the sub-agent's turn.
- **From now on.** `listen` hears until its `Subscription` is closed, or the runtime is. Nothing is
  replayed, and nothing happens in a session before its first turn: whoever listens right after `createSession`
  hears all of it. A client that opens while a turn runs asks `turnService.findUnfinishedTurn(sessionId)`
  (over REST a session's `turnId` and `turnStatus`) and listens to the session.
- **With what sets the turn going.** A turn's listener is given with `submit`, or put on a
  turn that exists with `turnService.listen` before it is answered, and is in place before the turn
  runs or goes on, so it misses nothing and hears nothing said before. It is told first, on the caller's
  thread, which turn it hears and its place (`onListening(turnId, place)`), and is let go at the
  turn's end; a host that streams a turn to its first standstill closes the place in `onWaiting` or
  `onEnded`, which come after everything the turn said up to there, and one whose client left closes
  it then. Whoever does not listen passes `TurnListener.NOBODY`. A message a guard refuses is
  thrown by `submit` itself, and no listener stays behind.
- **One process.** Listeners are told inside the process that runs the turn. With a task queue
  shared by several nodes, a listener on another node hears nothing, a turn's `onWaiting` and
  `onEnded` included; how a turn stands is right on every node (`findUnfinishedTurn`, `findTurn`), and so
  are the waits for it ([Waiting until the work is done](#waiting-until-the-work-is-done)).

### What a turn tells

A `TurnEvent` is a whole step: a `kind`, the session and the turn it is from, the turn that started
that one (`parentTurnId`, set for what a sub-agent does), and `details` — plain values, so the
event is the same in a buffer and on the wire. `event.event()` gives the runtime's own kinds in
their typed form: what the loop reports (`TurnStreamEvent`, and as a `TurnInterruptionEvent` a
question one of its calls asks) and what the runtime adds about the turn as a whole
(`SessionStreamEvent`). Each of the two is sealed; they share no sealed root, so a `switch` over
`event.event()` needs a `default`.

| Kind | Tells |
|------|-------|
| `asking_llm` | the model is asked — before every call of the model |
| `tool_call_started`, `tool_call_result`, `tool_call_failed` | a tool call and how it came out |
| `approval_requested`, `input_requested` | a call asks — for an approval, or anything else — told the moment it asks, also while other calls run |
| `approval_resolved` | an approval has its answer — approved, rejected, or timed out |
| `waiting` | the turn stands still for an answer; told again when it stands still anew after one |
| `resumed` | something the turn waited for has been answered, told for each answer; other questions may still be open |
| `steered` | a steering message entered the turn |
| `turn_usage` | what the turn has cost |
| `done`, `error`, `cancelled` | the turn came to its end, failed (with its `TurnFailure`), or was cancelled; an event kept as `error` with the status `CANCELLED` (before `cancelled` existed) still reads as `Cancelled` |
| `sub_agent_started`, `sub_agent_done` | a turn another turn started — or a sub-agent another turn started in the background — begins (with the agent's `origin` — `this project`, `the user's home` — where it has one) and ends — told for every sub-agent that is over, however it ended: `status` says how (`COMPLETED`, `INCOMPLETE`, `CANCELLED`, `FAILED`), `text` is its answer, `error` why a failed one broke off; `parentTurnId` is the calling turn |
| `message` | a whole message is in the conversation |

A `TurnDelta` is a piece of a message while the model writes it: its `kind()` is `TEXT` (the
answer) or `THINKING` (the model's readable reasoning), `text()` the piece. A listener that does
not show a message as it grows leaves `onDelta` alone and misses nothing: the whole message comes as
the `message` event, a turn's answer with `onEnded(turn)`.

Over REST the same steps are the frames of the chat and session streams
([REST API](./rest-api.md#chat)). The wire has its own spelling: an enum value is lower case there
(`completed`, `needs_approval`) and a frame leaves out the fields that are not set, while the Java
events and the stored data keep the enum names.

A plugin tells of something of its own with an event of its own kind, through
`SessionEventPublisher` — `review.started`, `skill.loaded` (a skill and where it was found). It
comes out of `event()` as `SessionStreamEvent.Other` and is read with the plugin's `EventType`:
`event.as(SkillPlugin.SKILL_LOADED)`.

### What changes about a session

A `SessionLifecycleEvent` is one of `Opened` (with the `Session`; a session's
listener hears it for the sessions opened beneath it), `Renamed` (a title was found or given),
`StatusChanged` and `Deleted`. The status is one
`SessionStatus` for a session and every session beneath it, by one rule in this order:

| Status | When |
|---|---|
| `NEEDS_APPROVAL` | a tool call somewhere in the tree waits for an approval |
| `NEEDS_INPUT` | else something in the tree waits for another answer |
| `BUSY` | else something works: a turn runs, waits for its tools or stands in line, a message waits to be taken up, a sub-agent in the background works or its answer is on its way |
| `IDLE` | else |

A question outweighs work: it shows the moment it is asked, also while other calls or sub-agents
still work, and once it is answered and something still works the status is `BUSY` again. A turn
still goes on only once nothing of it works; `awaitIdle` waits for that. `needsAnswer()` is true for `NEEDS_APPROVAL` and `NEEDS_INPUT`.
`StatusChanged` names the session at the top of the tree and is told only when the status differs
from the one told last; `turnService.getSessionStatus(sessionId)` reads it at any time.

A list of sessions follows no turn. The management keeps each session's status with the session
(`ManagedSession.status()`, read with `SessionManagement.getSessions`, `getSession`, and `findSession`
where the session may not be there) and tells what changes
about a user's sessions:

```java
registry.get(SessionManagement.class).listen(userId, event -> {
    switch (event) {
        case SessionLifecycleEvent.Opened opened -> addRow(opened.sessionId());
        case SessionLifecycleEvent.Renamed renamed -> rename(renamed.sessionId(), renamed.title());
        case SessionLifecycleEvent.StatusChanged changed -> badge(changed.sessionId(), changed.status());
        case SessionLifecycleEvent.Deleted deleted -> removeRow(deleted.sessionId());
        default -> { }  // the family may grow in a minor release
    }
});
```

A runtime without `ManagementPlugin` has no such feed, and nobody there deletes a session. A
plugin that wants every session contributes a `SessionLifecycleListener`, or a `SessionListener`
to hear the turns too; a contributed listener is told on the thread of whoever reports.

