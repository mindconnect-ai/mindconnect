- **agents:** **Java API before 0.9.0, old → new:**
  - listeners say `on…` on every level: `TurnListener.event`/`delta`/`waiting`/`ended`/`listening` →
    `onEvent`/`onDelta`/`onWaiting`/`onEnded`/`onListening`; `SessionLifecycleListener.session` →
    `onEvent`; `ToolCallListener.asked`/`ended` → `onAsked`/`onEnded`;
    `AccessAuditListener.decided`/`changed` → `onDecided`/`onChanged`.
