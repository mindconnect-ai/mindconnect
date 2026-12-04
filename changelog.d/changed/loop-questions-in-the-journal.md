- **agents:** **a bare loop keeps what its tool calls ask in its journal, as a session does — and a turn stands
  still only once nothing of it works.** A question is an `INTERRUPTION` message of the `TurnJournal`,
  `AgentLoop.resume` writes the answer onto it, and a loop made anew on the same journal resumes the turn. A
  journal of your own needs one more method, `updateMessageMetadata` (one step per message, as
  `SessionStore` has it). An executor of your own tells a `ToolCallListener` what a call asks and ends with
  instead of handing results to the round: `AgentRoundToolExecutor.execute` takes the call's state
  (`ToolCallState`) and the listener, `lost(callId)` replaces `result`; `ToolResult`, `waitingInterruptions`,
  `answer` and `turnEnded` are gone, and `AgentRound.execute` takes the `TurnContext`. A turn one call of
  which asks while another still runs lists the question but reads `WAITING` (its session `BUSY`) until every
  call has ended or asks: `run`, `resume`, `awaitStandstill`, `awaitIdle`, `mc ask` and `mc resume` come back
  with all the questions, and `waiting` is told then. For a session tree work outweighs a question.
