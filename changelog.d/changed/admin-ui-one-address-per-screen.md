- **admin UI:** **every Admin UI and chat screen has one address.** The `/api` segment is gone:
  `/admin/api/<x>/**` is now `/admin/<x>/**` (agents, sessions, skills, tools, llm-configs, memories,
  migrations, namespaces, access, profile, connections, user-tools, notifications, tasks, about, icons,
  stream; the API explorer is `/admin/api-explorer`), `/chat/api/**` is now `/chat/**` (sessions, streams,
  tool-connections), and the browser's voice path is `/chat/voice` (`mindconnect.voice.browser-path`).
  The browser loading a screen gets the branded app shell, the app fetching it the page, from the same
  URL; the forwarding filter is gone. Actions, dialogs, uploads and streams are sub-paths of their screen.
  `/api/**` and `/v1/**` are unchanged. `/index.html` and `/login.html` are no longer served (use `/` and
  `/login`); `/`, `/login` and the 403 page `/no-access` are UI endpoints now.
