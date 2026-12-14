- **Sessions:** `TurnService.cancel(turnId)` no longer stops a turn of another
  namespace: like `findTurn` and `steer`, it sees only the turns of the
  caller's namespace and ignores any other id, as it ignored an unknown one.
