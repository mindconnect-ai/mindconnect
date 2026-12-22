- **Admin UI:** **your chats are in the side navigation, on every page.** The chat's history was a
  drawer that slid over the conversation and existed on the chat page only. **New chat** is now the
  first entry of the navigation and the chats follow under **Recents**, with their state, their
  branches and the menu to rename or delete one; collapsed to its rail the navigation keeps **New
  chat** and drops the list. A host tells the chat that it lists the chats (`ChatHost.showsChatHistory()`);
  the chat brings them as a `MenuContribution`. A host that does not, and a feature that chats in a
  session type of its own (`ChatShellComponent.History`), keep the drawer.
- **Admin UI:** **AI, Tools, Data, Install and API are behind Settings.** An admin's navigation showed
  them beside the chat on every page. The everyday menu now holds **Chat**, what extensions add beside
  it, **Settings** and the chats; a page under Settings lists the shipped groups alone, with **Back to
  app** on top. URLs and the group ids extensions contribute to (`nav-group-ai`, `nav-group-tools`,
  `nav-group-data`, `nav-install`) are unchanged: an entry contributed to one of them shows under
  Settings, any other entry in the everyday menu. A user who is no admin sees what they saw before.
- **Admin UI:** **a module adds to the menu through `MenuContribution`, and its entry stays current.**
  `AdminMenuContribution` is gone: a contribution now names its entry (`id()`), gives its `UiMenuItem`s
  for a `MenuRequest` and may `watch` for changes; the menu then replaces that entry on every open page.
  The page's stream (`/admin/stream`) is made of `LiveParticipant`s. A chat is **new** until the chat
  had it on screen, kept at the session (`chat.shownAt`) instead of in the browser session; stored
  sessions are marked as shown by a migration.
