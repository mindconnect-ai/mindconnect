- **agents:** **what a tool call asks, and its result, are written into the session by the call itself.** A
  question — an approval, `ask_user` — is a message of type `INTERRUPTION` in the session that asked, and the
  answer is written onto it: the first answer counts, an answer of the wrong kind is not delivered, and
  `AnswerDelivery.notDelivered()` says so for the caller's own answers. The history, `getMessages` included,
  holds these messages; no model is sent one (`TurnHistory.asModelReadsIt`). A question and a result are told
  when the call asks or ends, and the answered question is told again as a `message` under the same id. A turn
  reads `INTERRUPTED` as soon as one call asks, also while the calls beside it run; `waiting` may be told
  more than once, `resumed` for each answer. A rejection by the approval time limit is no refusal: the same
  call asks again. A turn that fails stops its calls and closes them like a stopped one. Messages of a turn
  that has not ended are not deleted (`deleteFrom`, `deleteRange`: `IllegalStateException`, REST 409).
  `TurnService.answer` is no default method any more; `SessionStore.updateMessageMetadata` returns the
  message, and `SessionEventTranslator` has `interrupted(Interruption)`, `resolved(callId, resolution)` and
  `resumed()`. Turns that wait for an answer when the upgrade is made are not carried over.
