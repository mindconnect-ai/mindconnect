- **admin UI:** **the admin application can run in an app shell.** With `MC_SHELL_ENABLED=true` (`shell.enabled`)
  a generic shell signs people in and frames the screens: Chat, Agents, LLM configs and Settings in an app bar,
  the admin's menu as the navigation, "My account" with personal API tokens and "People". Other applications
  join the same shell as modules (`mc-shell-api`). Off by default; without the switch nothing changes.
