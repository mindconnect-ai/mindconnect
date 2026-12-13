- **agents:** **Upgrade — a session handle hands out a `TurnHandle` for each turn.** `submit` returns
  the `TurnHandle` instead of the `TurnId` (`.turnId()` gives it), and `findTurn` returns
  `Optional<TurnHandle>` (`.getTurn()` reads the turn); a turn handle reads, waits for, listens to,
  steers and cancels its turn, while what turns ask is still answered on the session. New on the
  session handle are `findUnfinishedTurn()`, `getOpenInterruptions()`, `getWaitingMessages()` and
  `withdrawMessage`. A handle is held by its runtime only while a listener put through it is in
  place, so one that only asks needs no `close()`.
  The chat UI, the REST API and voice now work on these handles, and `SessionTurnService` is gone:
  the access check hands out the handle, opened for the caller it checked —
  `SessionAccess.require(id, caller, action)` (the stored session is `requireSession`) and
  `SessionOwnership.owned(id, user)` (`ownedSession`); an answer of the wrong kind becomes a 409 through
  `ConflictException.requireRightKind`. `SessionAccess`, `Oversight` and `SessionOwnership` take the
  `ManagementRuntime` instead of the `PluginRegistry`. `ChatUiInput` no longer takes a `SessionTurnService`.
