- **Admin UI:** **your chats are in the side navigation, on every page.** The chat's history was a
  drawer that slid over the conversation and existed on the chat page only. **New chat** is now the
  first entry of the navigation and the chats follow under **Recents**, with their state, their
  branches and the menu to rename or delete one; collapsed to its rail the navigation keeps **New
  chat** and drops the list. A host tells the chat that it lists the chats (`ChatHost.showsChatHistory()`)
  and reads the rows from the new `ChatHistorySource` bean; a host that does neither, and a feature that
  chats in a session type of its own (`ChatShellComponent.History`), keep the drawer.
