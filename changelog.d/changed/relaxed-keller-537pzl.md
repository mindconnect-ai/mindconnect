- **Admin UI:** **your chats are in the side navigation, on every page.** The chat's history was a
  drawer that slid over the conversation and existed on the chat page only. **New chat** is now the
  first entry of the navigation and the chats follow under **Recents**, with their state, their
  branches and the menu to rename or delete one; collapsed to its rail the navigation keeps **New
  chat** and drops the list. A host tells the chat that it lists the chats (`ChatHost.showsChatHistory()`)
  and reads the rows from the new `ChatHistorySource` bean; a host that does neither, and a feature that
  chats in a session type of its own (`ChatShellComponent.History`), keep the drawer.
- **Admin UI:** **AI, Tools, Data, Install and API are behind Settings.** An admin's navigation showed
  them beside the chat on every page. The everyday menu now holds **Chat**, what extensions add beside
  it, **Settings** and the chats; a page under Settings lists the shipped groups alone, with **Back to
  app** on top. URLs and the group ids extensions contribute to (`nav-group-ai`, `nav-group-tools`,
  `nav-group-data`, `nav-install`) are unchanged: an entry contributed to one of them shows under
  Settings, any other entry in the everyday menu. A user who is no admin sees what they saw before.
