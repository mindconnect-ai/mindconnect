- **admin UI:** the access, namespace-group and agent screens do their work in plain UI services
  (`ai.mindconnect.agent.admin.ui.service`) and the screens link through route classes instead of controller
  methods; URLs and answers are unchanged, except that a missing agent and an agent without a name now answer
  404 and 400 instead of 500.
