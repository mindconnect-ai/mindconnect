- **agents:** **Upgrade — a session handle hands out a `TurnHandle` for each turn.** `submit` returns
  the `TurnHandle` instead of the `TurnId` (`.turnId()` gives it), and `findTurn` returns
  `Optional<TurnHandle>` (`.getTurn()` reads the turn); new are `findUnfinishedTurn()`,
  `getOpenInterruptions()`, `getWaitingMessages()` and `withdrawMessage`/`withdrawAllMessages`. A
  handle is held by its runtime only once it listens, so one that only asks needs no `close()`.
