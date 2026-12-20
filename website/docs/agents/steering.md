---
title: Steering and follow-ups
description: Talk to a turn while it runs, queue the next question behind it, read and withdraw what waits, cancel a turn.
---

# Steering and follow-ups

Demos: `SteeringDemo` and `FollowUpDemo` in `agents/demo/mc-agent-session-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

## Steering a running turn

`SteeringDemo` lets the turn look up three vendors one at a time; when the first lookup starts, the
program says "leave vendor C out" into the running turn. The turn takes the message up once the
lookup under way is done, before the model is asked again, and the listener is told the moment:

```java
CountDownLatch firstLookup = new CountDownLatch(1);
CompletableFuture<Turn> over = new CompletableFuture<>();
session.submit(SessionTurnRequest.text(task), new TurnListener() {
    @Override
    public void onEvent(TurnEvent event) {
        switch (event.event()) {
            case TurnStreamEvent.ToolCallStarted call -> {
                System.out.println("  " + call.toolName() + " " + call.arguments());
                firstLookup.countDown();
            }
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  -> " + result.result());
            // The moment the turn takes the message up, between two model calls.
            case SessionStreamEvent.Steered taken ->
                System.out.println(">> taken into the turn: " + taken.text());
            default -> {
            }
        }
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
// The message goes into the turn of the session that has not ended, while the first lookup is underway.
firstLookup.await();
session.steer(correction);
over.join();
```

## A follow-up in line

`FollowUpDemo` sets a question going with `submit` and asks the next one with `run` meanwhile: the
second stands in line as a turn of its own until the first is over. Unlike a steered message, the
first turn never reads it:

```java
// Each answer printed whole once its turn is over: the two turns' tokens would interleave.
TurnHandle comparison = session.submit(SessionTurnRequest.text(compare), event -> {
});
// Asked while the first turn runs: it waits in line behind it, so both are over when it returns.
Turn answer = session.run(SessionTurnRequest.text(cheapest));

System.out.println("> " + compare);
System.out.println(comparison.getTurn().text());
System.out.println("> " + cheapest);
System.out.println(answer.text());
```

## By session id

A program that lets its user talk while a turn runs, or comes back to a session
after a restart — here by id, as a host does; a `SessionHandle` has the same for its session as
`runtime.openExistingSession(sessionId)`, `steer(text)`, `findTurn(turnId)`, `getMessages()` and `cancel()`:

```java
Optional<Session> stored = sessionService.findSession(sessionId);   // continue after a restart
TurnId turnId = turnService.submit(TurnRequest.text(sessionId, "Compare the vendors."), listener);
Steering steering = turnService.steer(turnId,                       // into the turn under way
        List.of(ContentPart.text("Skip vendor C, they went out of business.")));
Turn next = turnService.run(TurnRequest.text(sessionId, "Then summarise it in three lines."));  // in line behind it
Optional<Turn> turn = turnService.findTurn(turnId);                 // how a turn stands
List<TurnMessage> messages = sessionService.getMessages(sessionId); // what the session stored, oldest first
turnService.cancel(turnId);                                         // stop it; it ends cancelled
```

- `findSession(sessionId)` is empty when there is no such session; a session outlives the
  process only in a durable store (files, Postgres).
- A turn outlives the process only on a durable queue: with sessions on files
  (`dataDirectory(...)`), install `FileTaskQueuePlugin` and set `task-queue.persistence=file` too, and a turn
  waiting for an approval is found by `turnService.findUnfinishedTurn(sessionId)` after a
  restart and answered with `resume` (see [On files](./persistence/files.md#turns-on-files)).
- `steer` names the turn: the id `submit` returned, or the one
  `turnService.findUnfinishedTurn(sessionId)` finds. The turn reads the message — text, with
  an image or a document beside it — between two rounds: after the tool calls of the
  model's current answer are done and before the model is asked again; a model call under
  way is not interrupted (that is `cancel`). Every steering message waiting then goes in
  together, and each is told as a `steered` event, which carries its
  text. A turn that waits for an answer reads the message once it is answered; the message
  answers nothing. Steering messages are kept by the session store, so they survive a restart.
- `steer` returns `Steering.ACCEPTED` when the turn took the message. An accepted message
  is never lost: a turn that ends before reading it — cancelled, failed — hands it on as
  the session's next turn. `TURN_NOT_RUNNING` says the turn has ended and nothing
  happened; `run` is then the way (`SteeringDemo`).
- `run` while a turn of the session runs or waits stands in line behind it and waits that
  long: the turns of a session run one after the other. `submit` queues the same way and
  returns at once. Unlike a steered message, the turn under way never reads it (`FollowUpDemo`).
- `sessionService.getMessages(sessionId)` returns every message the session stored — the user's,
  the tool calls, what they asked and their results, the answers of all its turns — in order;
  `turnService.getMessages(sessionId, turnId)` those of one turn. A hook on
  `MODEL_CALL` changes what the model reads, not this.

`turnService.getWaitingMessages(sessionId)` lists the steering messages
and follow-ups that wait, each with its `content` (`text()` joins its text parts);
`withdrawMessage(sessionId, messageId)` and `withdrawAllMessages(sessionId)` take them back. Withdrawing returns `false` for a
message already taken up or a follow-up that has started. A `SessionHandle` has the same three for its
session: `getWaitingMessages()`, `withdrawMessage(messageId)`, `withdrawAllMessages()`.

An agent belongs to its session: a turn names the session and runs as the
session's agent (`sessionService.changeAgent(…)` changes it). What plugins
provide, a host asks the `PluginRegistry` for that it handed to the builder
(`registry(registry)`): `registry.get(X.class)`.

