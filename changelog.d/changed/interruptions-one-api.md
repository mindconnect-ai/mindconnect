- **agents (REST, chat, CLI):** **what a tool call asks a person is one API for every kind.** A question of
  `ask_user` could not be seen or answered over REST or in the chat; only approvals could. Now
  `GET /api/sessions/{id}/interruptions` lists every open question (`id`, `kind`, `toolName`, `details`,
  `sessionId`, `turnId`, `requestedAt`) and `POST …/interruptions/{interruptionId}/answer` answers one with
  `{approved, remember, note}` or `{text}`; the response says what arrived (`{delivered, turns, reason}`: 200,
  404 `NOT_OPEN`, 409 `WRONG_KIND`). The frames are `interruption_requested` (with the `interruption`) and
  `interruption_resolved` (`interruptionId`, `verdict` `APPROVED`, `REJECTED`, `TIMED_OUT`, `ANSWERED`);
  `incomplete` and `attached` list `interruptions`. The chat draws a card for a question with a field for the
  reply, and a call whose approval timed out says so on its card. **Action needed:** `…/approvals`,
  `approval_requested`, `approval_resolved` and `pendingApprovals` are gone; `mc --json` lists an interruption
  with `toolName` and `details`. `TurnService` has the facade's verbs: `findTurn`, `getMessages`, and
  `submitResume(turnId or sessionId, answers)` for `resume` and `answer`, which returns the
  `AnswerDelivery`, as `SessionRuntime.submitResume` does now, and takes no listener: who wants to hear
  an answered turn go on listens first, with the new `TurnService.listen(turnId, listener)`.
