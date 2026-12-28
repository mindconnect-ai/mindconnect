- **agents:** **an agent with `code_execute` no longer breaks its Tools tab.** On an installation that
  runs code in a workspace provider's environments, the agent editor answered 500 as soon as
  `code_execute` was among an agent's tools, and kept doing so until the tool was removed some other
  way: describing the tool outside a session made its provider throw. It now reports the tool as
  unavailable for that request, as every other provider does.
