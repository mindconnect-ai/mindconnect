- **agents:** **a stored or sent tool call names its tool `toolName`, no longer `name`**, as in Java. The
  migration `tool-calls-follow-java-names` rewrites the messages of every session, files and Postgres alike.
- **admin UI:** **one URL per screen.** The MCP gateway and registry screens answer their pages on the page URL
  (`/mcp-gateway/new`, `/registry/{id}`, …) only; the `/api` copies of these GETs, `/chat/api/` with a trailing
  slash and the chat stream's `from` parameter (now `lastSeq` only) are gone.
- **admin UI:** `/admin/api/skills/{id}/markdown` is gone; `/api/skills/{id}/markdown` gives a skill as `SKILL.md`.
