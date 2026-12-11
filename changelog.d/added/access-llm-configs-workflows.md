- **agents:** **Grants on LLM configs and workflows.** An LLM config's grant
  restricts picking it as a model (the chat's picker, switching a chat or a
  Responses API call), not a stored agent's own model or the system's calls; a
  workflow's grant hides and refuses its chat tool `workflow_<id>`, while
  starting a workflow directly stays the admins'. Access field and buttons in
  the Admin UI, kinds `llm-configs` and `workflows` under `/api/access`. See
  [Groups and grants](https://mindconnect-ai.github.io/mindconnect/agents/permissions#groups-and-grants).
