- **workflows:** **An agent a workflow step defines inline is no longer stored.** It lives in the
  step's session only: it no longer shows in the agent list and cannot be called by name, runs with
  different values in the spec no longer see each other's, a stored agent of the same name stays as it
  is, and running such a workflow needs `USE` on the agent's name and model instead of `MANAGE`.
  Agents earlier runs stored stay ordinary agents; delete them by hand if no longer wanted.
  Its id is made from the id its workflow is stored under and the step, so it stays when the workflow is
  renamed; memory and agent-scoped vector stores an inline agent wrote before are not found under it. A
  run of a workflow stored nowhere cannot define an agent inline.
