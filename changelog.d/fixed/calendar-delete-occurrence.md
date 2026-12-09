- **tools:** **`calendar_delete` no longer deletes a whole recurring series
  when one occurrence was meant.** On CalDAV every occurrence carries the
  series' id, so deleting "this Tuesday's jour fixe" removed every Tuesday.
  A recurring appointment now needs `occurrence` (its start as
  `calendar_events` lists it; the others stay, the series gets an `EXDATE`)
  or `series: true`; without either the call is refused and says so.
  `calendar_events` marks such appointments `[repeats]`. A store says it with
  the new `CalendarEvent.recurring` and deletes one occurrence through
  `CalendarStore.deleteOccurrence`.
