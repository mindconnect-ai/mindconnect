# 0010: The shared browser runs on the server, one context per chat, mirrored in the admin UI

Status: accepted · 2026-12-19

## Context
An agent should operate a browser window that the user sees and can take over.
Of a browser extension, an external Playwright MCP server and a browser on the
server, only the last works for every admin UI user without an install and
can be shown in the admin UI.

## Decision
Playwright's Chromium from `PlaywrightSharedBrowser` holds one `BrowserContext`
per root session (`ToolCallScope.rootSessionId()`), closed when idle. The
`browser_*` tools live in `agents/tools/core/mc-agent-tools-web-browser`,
plain Java. The model reads a page as a text snapshot of its accessibility
tree with a ref on every operable element and acts by ref, never by pixel
coordinates. `browser_handover` interrupts with `Interruption.USER_INPUT` as
`ask_user` does, and the turn pauses while the user acts. Navigation goes
through `WebAddressPolicy`.

The admin UI mirrors the context: CDP `Page.startScreencast` frames go over a
WebSocket to a panel beside the chat, the user's mouse and keyboard come back
over it. Endpoint and panel live in `mc-agent-admin-ui-rest` only. The user's
input is taken during a handover or after the user takes control explicitly.

## Consequences
Screenshots reach the model only once `ToolOutput` carries `ContentPart`s
beyond text; until then the snapshot is its only view. The agent never types
credentials: a login is a handover. Page content is untrusted input. An
extension or an external MCP server is not the way to this feature.
