- **admin UI:** **signing in starts on `/shell/sign-in`, not `/login`.** The page carries the installation's
  title and logo, not the branding of the host name it is asked under, and `/` now needs a sign-in like every
  screen. `/admin/logout` still signs out. `MC_SHELL_ENABLED=false` brings back the Admin UI's own frame, its
  `/login` page and what was open before.
