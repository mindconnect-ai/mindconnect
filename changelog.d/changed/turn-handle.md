- **agents:** **Upgrade — a session handle hands out a `TurnHandle` for each turn.** `submit` returns
  the `TurnHandle` instead of the `TurnId` (`.turnId()` gives it), and `findTurn` returns
  `Optional<TurnHandle>` (`.getTurn()` reads the turn); a turn handle reads, waits for, listens to,
  steers and cancels its turn, while what turns ask is still answered on the session. New on the
  session handle are `findUnfinishedTurn()`, `getOpenInterruptions()`, `getWaitingMessages()` and
  `withdrawMessage`. A handle is held by its runtime only while a listener put through it is in
  place, so one that only asks needs no `close()`.
  The chat UI, the REST API and voice now work on these handles, and `SessionTurnService` is gone:
  open the session with `ManagementRuntime.current().openExistingSession(id)` after the access check
  and use the handle; an answer of the wrong kind becomes a 409 through
  `ConflictException.requireRightKind`. `ChatUiInput` no longer takes a `SessionTurnService`, and
  `VoiceContext` takes the `ManagementRuntime` in its place.
