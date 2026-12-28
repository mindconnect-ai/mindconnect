- **agents:** **`ToolHook.CALL` is a hook point for every tool call, in a turn or outside one.** A hook
  there reads the call, the tool's binding and whose call it is (`ToolExecution`), not the session or
  the turn, and a turn runs it around `SessionHook.TOOL_CALL`. The check that a user may use a tool
  (`ToolAccessHook`) now stands there; hooks at `SessionHook.TOOL_CALL` work as before.
