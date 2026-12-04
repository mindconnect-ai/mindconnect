- **agents:** **what a tool call asks, and its result, are written into the session by the call itself.** A
  question — an approval, `ask_user` — is a message of type `INTERRUPTION` in the session that asked, and the
  answer is written onto it: the first answer counts, an answer of the wrong kind is not delivered, and
  `AnswerDelivery.notDelivered()` says so. A question stays open and answerable while the calls beside it run
  on or are answered, and each call's result is stored and told when that call ends. `TurnService.answer` is
  no default method any more. Turns that wait for an answer when the upgrade is made are not carried over.
