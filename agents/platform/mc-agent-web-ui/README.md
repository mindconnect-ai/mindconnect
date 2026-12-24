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
- `src/chat/entry-node.ts` and `interruption-node.ts` draw entries and questions as semantic-ui nodes, with
  the classes of the server-side chat, whose stylesheet the page uses.
- `src/chat/chat-view.ts` joins them: it attaches to the session stream, reads the messages after every
  `attached` frame, turns changes into patches, and reads the messages again when a turn ends. Buttons
  call client handlers, which call the API.

A second browser on the same session shows the same: nothing is kept on the server for a page.

## What it leaves out

Attachments and images in messages, regenerating and deleting messages, the list of waiting messages,
reviewer cards, token usage, the welcome message, the calls of a sub-agent that ran before the page was
opened (its call and answer are shown), a sub-agent inside a sub-agent (drawn beside it), the link to a
sub-agent's session, and the download of a long tool result. The markdown escaping is the short form of
the server's `MarkdownText`: it keeps `<` in code and escapes it everywhere else, tables included.
