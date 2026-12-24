# mc-agent-web-ui

The chat as a client-side page: semantic-ui nodes built in the browser over the REST API and its event
streams. So far it is the conversation of one session, written to find out what a client-side chat takes.

```bash
npm install
MC_BACKEND=http://localhost:8080 npm run dev   # the page at http://localhost:5173/ui/
npm test                                       # the transcript and the markdown escaping
npm run build                                  # type check and bundle into dist/
```

`/ui/` lists the caller's sessions; `/ui/#<sessionId>` opens one. The backend is any host of the REST API,
by default the admin UI app on port 9090.

## How it works

- `src/api/` is the server as the page calls it: one method per request, and the frame streams.
- `src/chat/transcript.ts` holds a conversation as entries. It reads them from the stored messages and
  keeps them up with the frames of the session stream; each frame answers what changed.
- `src/chat/conversation-reader.ts` reads what a session stores: its messages and, under each sub-agent
  call, the session that call started (`parentToolCallId` of a child session names the call).
- `src/chat/entry-node.ts`, `interruption-node.ts` and `composer-node.ts` draw entries, questions, and the
  form with the waiting messages, the attachments and the token usage as semantic-ui nodes, with the
  classes of the server-side chat, whose stylesheet the page uses.
- `src/chat/markdown.ts` keeps tags out of markdown the chat did not write; it is the server's
  `MarkdownText`, held by the same cases.
- `src/chat/chat-view.ts` joins them: it attaches to the session stream, reads the messages after every
  `attached` frame, turns changes into patches, and reads the messages again when a turn ends. Buttons
  call client handlers, which call the API.

A second browser on the same session shows the same: nothing is kept on the server for a page.

## What it leaves out

- **Reviewer cards.** The session stream of the API carries no reviewer events.
- **That a past turn was cancelled or failed.** The note stands while the page is open; the stored
  messages do not say it, so a page opened later shows the turn without it.
- **A sub-agent inside a sub-agent, while it runs.** Its frames arrive beside its parent's, so its card
  stands beside the parent's until the turn ends; read from the store it stands inside it.
- **Dictation, the settings and directory dialogs, forking a chat.** They belong to the composer of the
  server-drawn chat, not to the conversation.

A message sent while a turn runs is answered by the API only when its own turn begins. The view
therefore does not wait for the answer but reads the session's waiting messages shortly after sending.
