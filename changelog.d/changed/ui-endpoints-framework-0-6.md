- **Admin and chat UI on mc-semantic-ui 0.6 (`0.5.1-SNAPSHOT`):** the chat's turn and stream cancels (204), its
  stream list, cached file content and the upload-limit toast, and the admin's icon catalog, pricing section and
  speech test are `@UiEndpoint` methods now; their Spring controllers and advices are gone. `GET /mcp-gateway/{id}`,
  `/registry/{id}/edit` and `/registry/{id}/entry/{entryId}` (and the registry's actions) answer 404 for an unknown
  id instead of the list; a trailing slash reaches the same screen.
