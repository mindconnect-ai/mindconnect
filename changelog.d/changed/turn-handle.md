- **agents:** **Upgrade — a session handle hands out a `TurnHandle` for each turn.** `submit` returns
  the `TurnHandle` instead of the `TurnId` (`.turnId()` gives it), and `findTurn` returns
  `Optional<TurnHandle>` (`.getTurn()` reads the turn); a turn handle reads, waits for, listens to,
  steers and cancels its turn, while what turns ask is still answered on the session. New on the
  session handle are `findUnfinishedTurn()`, `getOpenInterruptions()`, `getWaitingMessages()` and
  `withdrawMessage`. A handle is held by its runtime only while a listener put through it is in
  place, so one that only asks needs no `close()`.
  The chat UI and the REST API now work on these handles: `ChatUiInput` no longer takes a
  `SessionTurnService`, and `SessionTurnService` lost the methods a handle offers (`submit` by parts,
  `steer`, `cancel`, `getWaitingMessages`, `withdrawMessage`).
