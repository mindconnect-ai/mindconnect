- **agents:** **the session REST API answers with the runtime's own types.** Protocol breaks
  for API clients: `POST …/steer` answers 204, or 404 with `TURN_NOT_RUNNING`; an interruption
  is the runtime's `Interruption` (its id is `call.callId`, the tool `call.toolName`) in the list,
  in `interruption_requested`, `attached` and `incomplete`; an answer takes `text` instead of
  `note` and answers `{turns, notDelivered}` instead of `delivered`; waiting messages carry
  `content` instead of `text`; sessions, `POST /api/sessions` and `PUT …/working-dir` use
  `workingDirectory` and `additionalDirectories`; a queued transcription job has every field of
  the polled one. Where users may not choose directories, the chat's chooser now refuses a
  change as the REST API already did.
