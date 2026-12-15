- **agents:** **a session handle hands out a `TurnHandle` for each turn.** `submit` returns it
  (`.turnId()`), `findTurn` an `Optional<TurnHandle>` (`.getTurn()` reads the turn); a turn handle
  reads, waits for, listens to, steers and cancels its turn, while what turns ask is answered on the
  session. The session handle also has `findUnfinishedTurn()`, `getOpenInterruptions()`,
  `getWaitingMessages()` and `withdrawMessage`. The chat UI, the REST API and voice work on these handles.
