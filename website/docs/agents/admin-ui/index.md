---
title: Admin UI
sidebar_position: 3
---

# Admin UI

The **Agent Admin UI** (`mc-agent-admin-ui-app`) is the visual console for the
runtime. It runs on **http://localhost:9090**.

## Running it

By default the Admin UI runs **without authentication** — no Keycloak, no
Docker, no database. It starts immediately and logs you in as a fixed dev user
(`mc_user`). The only required setting is the encryption key for stored LLM
credentials:

```bash
export MINDCONNECT_ENCRYPTION_SECRET_KEY="change-me-to-a-32-char-secret!!!"
mvn -f agents/platform/spring/mc-agent-admin-ui-app/pom.xml spring-boot:run
```

The key must be **16, 24 or 32 characters** long (it is used directly as an AES
key) — any other length stops the start.

Open **http://localhost:9090** — you're in.

Under the hood this is the `mindconnect.auth.enabled=false` mode (the default):
all routes are permitted, CSRF is off, and no OIDC is wired. You can change the
auto-login username with `MC_DEV_USER`.

Keycloak login, branding, several brands in one process and who may work in which namespace are on
[Deploying the Admin UI](./deploying.md). What each section does follows.

## The main sections

The navigation has two faces. The everyday one holds **Chat**, what an
[extension](./extensions.md) adds beside it, and your chats. An admin of the
namespace also finds **Settings** there: it leads to the sections that shape
the namespace, filed under **AI**, **Tools**, **Data** and **Install**, with
**API** beside them. On a page under Settings the navigation lists those
sections alone, and **Back to app** on top returns to the chat. Somebody who is
a user of the namespace and no admin has no Settings: they see **Chat**, plus
what an extension opens to users.

Your chats are part of the everyday navigation, on every page outside
Settings: **New chat** is its first entry, and under **Recents** it lists your chats, newest first, each with
its state or age and, on hover, a menu to rename or delete it. **Move to
section…** in that menu files a chat under a section of your own — one that
exists or a new one you name there — and **No section** takes it back to
**Recents**. Sections stand above **Recents** in alphabetical order, fold shut
and open with a click, and the browser remembers which are shut; a section is
gone when its last chat leaves it. A section's own menu, beside its name,
renames it for every chat in it. The menu button
in the header collapses the navigation to a rail of icons, which keeps **New
chat** and drops the list, and brings it back; the choice is remembered. The
session list of a feature that chats in its own session type, such as a
builder, stays a drawer on that feature's page.

| Section | What you do there |
|---------|-------------------|
| **[Agents](./agents.md)** | Create, edit, delete and copy agents. In the detail view: configure tools and start or continue sessions. |
| **[Tools](./tools.md)** | Browse the available tools, inspect their schemas, and test a tool. |
| **[Skills](./skills.md)** | Create, edit and delete the instruction packs agents load on demand. |
| **[LLM Configs](./llm-configs.md)** | Create, edit, delete and **test** LLM configs. API keys come from environment variables. |
| **[MCP Servers](../mcp.md#registered-in-the-admin-ui)** | Register MCP servers and see the tools they bring. |
| **Workflows** | The embedded workflow admin UI (`mc-workflow-admin-ui-service`): edit, save and run workflows. |
| **[Vector Stores](./vector-stores.md)** | Manage vector-store templates and stores, upload files, run semantic searches. |
| **Memory** | Read and delete the long-term memory agents keep about users. |
| **[Registry](../registry.md)** | Import agents, LLM configs, workflows, skills and packages from GitHub. |
| **[Initial data updates](./initial-data-updates.md)** | Review and apply changes to the bundled seed data (agents, LLM configs, workflows). |
| **[Extensions](./extensions.md)** | What the jars on the classpath declare they bring, and the switch per namespace. |
| **API** | Embedded Swagger UI for the REST API under `/api/**`. |

## The task manager

The header carries a small badge that says what the task queue is doing right
now — `3 running · 2 waiting`, or `idle`. It is live: the page attaches to the
user's own server-sent event stream (`/admin/stream`) once, and the stream
stays attached while you navigate, so the count is current on every page
without polling.

The same stream carries what happens in your sessions while you are not
looking at them: a turn started or finished, a tool waiting for your answer, a
chat that got its title. The chat's history reflects it — a conversation in
which something works, a sub-agent in the background included, says `running`
where its age would be; once nothing works any more, one where a tool call
waits for an approval — its own or a sub-agent's — says `needs approval`, and one
where the agent asked you something says `needs input` — and it does so in
every tab, whichever one sent the message. The sessions table of an agent says
`Needs approval` and `Needs input` in its status column.

An open chat shows every turn of its conversation as it runs, whoever set it
going — you, another tab, the REST API, or the server itself when a sub-agent
that worked in the background reports back — from its first word through every
question it waits for to its answer, wherever that question is answered. A tool
you allowed shows as running until its result is in, and a reload at any point
shows the chat as it was, then goes on live.

**Files** in a chat's tools lists the session's directories: open, download, edit as text or
delete a file, or download a folder as a zip. With a virtual environment it shows the chat's
workspace there instead — see [Virtual environment](../virtual-env.md#the-files-dialog-of-the-admin-ui-chat).

One thing to know about tabs: over HTTP/1.1 a browser keeps at most six
connections open per site, and every stream the app holds is one of them —
the user stream on every page, plus the session stream on a chat. A few chats
in a few tabs reach that limit, and from then on every request queues behind
the streams and pages stop loading. The tabs count their streams together and
warn you once the sum comes within one of the limit; close the tabs you no
longer need and the notice goes away. Served over HTTP/2 there is no such
limit and no notice. To see what one tab holds, type `console.table(mc.streams())`
into the browser console: a chat page lists `user-stream` and one
`msg-list-…`, any other page only `user-stream`.

A click on the badge opens the task queue, the admin UI's Task Manager:

- **Running now** — the live tasks as a tree, the way the queue links them:
  a chat turn, under it the tool calls it dispatched, and under a `run_agent`
  call the sub-agent's turn. Every row shows the agent or tool, what it is
  doing (session title, round), the status (`running`, `queued`, `suspended`
  while a turn waits on its sub-tasks or a call for an answer, `cancelling`), the user it belongs to
  and how long it has been at it.
- **Finished recently** — the last tasks that completed, failed or were
  cancelled; a failed one opens to show the reason.
- **Cancel** — the ban icon on a row. Cancel is cooperative (a running task
  stops at its next checkpoint) and cascades: cancelling a turn takes its
  tool calls and sub-agents with it. It is offered for **your own tasks
  only** — the tasks whose session belongs to the signed-in user; other
  users' tasks are visible but not cancellable.

The dialog updates itself over the same stream while it is open.

## My tools

An agent brings the tools whoever built it chose. The **My tools** tab on your
profile is where you add your own — they are offered in every chat of yours, on
top of what the agent brings, and only in your chats.

Adding one is two steps: which tool, then how. The second step is where the
interesting part is:

- **Name in your chats.** Leave it empty and you are changing the agent's own
  entry for that tool. Give it a name — `email_arbeit` — and you get a *second*
  entry instead. Add the same tool twice with two names and you have one per
  account.
- **Account.** For a tool that runs on something you
  [connected](#connections), pick which one. *Whichever is my default* follows
  the mark on the Connections tab, so moving the default moves this tool with
  it; picking one fixes it, and the model cannot change it.
- **What to tell the model.** "Reads my work mailbox" is what lets it pick the
  right one of the two without being told every time.
- **Ask me before every call.** Only ever *adds* a question. It cannot take
  away one the agent already asks for — an approval is tightened by any layer
  and relaxed by none.

Switching one off takes it out of your chats without forgetting how it was set
up. Removing it forgets.

You can add only the tools the namespace's admins let users add — by default
the ones that only read ([Tools](./tools.md)). A tool you added that they take
away again stays on the tab but out of your chats. Tuning a tool the agent
already brings (a name, an account, a question before each call) is always yours.

**Sub-agents do not get them.** When an agent hands work to a sub-agent, that
sub-agent keeps the tools its own definition gives it — somebody chose that
list for a narrow job, and a research helper that silently gained the ability
to send mail would be a surprise nobody asked for. Your *connections* are a
different matter: a sub-agent whose own definition has a mail tool runs it on
your mailbox, because the call still runs as you. It uses your default account,
so if you keep two and mean the other one, do that part in the chat itself.

One thing you cannot do: switch on a tool the installation switched off. The
registry refuses it whoever asks.

## Connections

Some tools run on an account that is yours and nobody else's — a mailbox, a
calendar. The **Connections** tab on your profile is where you attach them.

One card per thing the installed tools ask for, with one or two ways to
attach an account.

**Connect** sends you to the provider's own sign-in page — Google, Microsoft —
and brings you back with the account attached. Nothing is typed here and no
password is stored: what comes back is a token, kept encrypted, renewed by
itself while you use it. If the provider ever refuses to renew it, the
connection says `expired` with the reason and *Connect* again is all it takes.

*Add manually* opens a form —
host, account, password, whatever that provider needs — and what you save is
yours alone: a password is stored encrypted and never shown to anyone,
including you. Everything else stays readable, so a typo in a hostname can be
corrected without typing the password again.

**You may attach several.** Two mailboxes, "Privat" and "Arbeit", are a normal
thing to have. One of them is the *default*: it is what a tool uses when a
chat does not say otherwise, and you can move that mark at any time. As soon
as you have two, the model is offered the choice — it sees exactly your names
and cannot invent a third — so "look in my work mail" does what it says.

Renaming is safe. Tools refer to a connection by a short, fixed form of the
name it had when you attached it; the label above it is yours to change.

Removing one takes the tools that used it out of service until you attach
another; the next connection of that provider takes over as default.

:::note For operators
A *Connect* button only appears where this installation has the provider's app
registration. The redirect it comes back to is
`https://<your host>/admin/oauth/callback`, and that exact address has to be
registered with the app — providers do not accept wildcards, so one entry per
installation.
:::

An installed tool that asks for an account you have not attached raises a
[notification](#notifications) on your next sign-in — that is the only nudge
you get, and it clears itself the moment you attach one.

## Notifications

Beside the task badge — which says what the *server* is doing — the header
carries a bell, which says what is waiting for *you*. It shows the number of
notices you have not read; a click opens the panel, and opening it is what
marks them read.

A notice is one line, sometimes a paragraph under it, and often a link to the
place that settles it: "Still to connect: E-Mail → Connect it". **Dismiss**
takes one off the list, **Dismiss all** clears it.

Where they come from: an installation is rarely finished the moment your
account exists. A tool may want a mailbox attached. On the first request after
you sign in, the installation looks at what the installed tools
[ask to be connected](../tools-per-user.md#running-on-the-users-own-account-connectionspec)
and raises one notice per connection that is still missing.

Two things follow from how they are stored, and both are deliberate:

- **A notice does not pile up.** The check runs on every sign-in and says the
  same thing every time; each notice carries the *condition* it stands for, so
  the second sign-in finds the entry that is already there — read or unread —
  and leaves it alone. Dismiss it and it is not raised at you again.
- **A notice clears itself.** Attach the account and the next sign-in stops
  reporting it; the entry disappears without your having to tidy up. Should
  the condition come back — a connection removed, a key revoked — you get a
  fresh notice rather than silence.

For hosts: anything can contribute a notice by handing `Notification.Draft`s
for whatever is missing right now to `NotificationService.raiseAll`.
`NotificationService` handles the collapsing, and its `resolveOthers` clears
what a check has stopped reporting. Where no `NotificationRepository` is assembled
there is no bell and nothing is raised.

## Time zone

Your agents read a time without an offset — "tomorrow at 16:16", a calendar
entry at `2026-09-25T16:16` — in your time zone, and show times in it; the
system prompt tells them which one it is. **Account → Time zone** on your
profile shows it and lets you change it; the next tool call uses the new one.

You rarely have to: the first time your browser is seen, the zone it reports
becomes yours. It happens once — travelling does not move your calendar
around, and a zone you chose is never overwritten. Until then (and for work on
nobody's behalf) the installation's zone applies: `MC_TIME_ZONE`
(`mindconnect.time-zone`), else the server's.

## Preferences

A screen may remember where you left it — the folder that was open, the view
you chose, the column you sorted by — and open there the next time, on any
device you sign in from.

For hosts: take the `PreferenceService` (`ai.mindconnect.user.port.in`, `mc-user-api`) from the
runtime, `runtime.get(PreferenceService.class)`, and keep what a screen remembers under a
*scope* of its own (`office.email`, `admin.agents`), as string values:

```java
preferences.merge(user, "office.email", Map.of("mailbox", mailboxId, "folder", folderId));
String folder = preferences.get(user, "office.email", "folder").orElse("INBOX");
```

Changing one value keeps the others of the scope, and a write that changes
nothing writes nothing, so storing the state on every navigation is fine.
Names are at most 64 characters, a scope holds at most 100 keys and a value at
most 4,096 characters. Preferences live beside the users — a file per user and
scope under `system/preferences/`, or the table `mc_user_preference` — and they
are **not** the user's variables: not encrypted, not passed to tools, not shown
under Variables. A value a tool should read belongs there instead. Where no
`PreferenceRepository` is assembled there is no `PreferenceService`; a screen
should treat that as "remembers nothing".

## Related

- [Environment variables](../environment-variables.md) — every variable you can
  set (API keys, models, Keycloak, …).
- [Tools per user](../tools-per-user.md#a-value-per-user-read-it-per-call) —
  how a tool reads a value each user sets for it.
- [LLM configuration reference](../llm-configs-reference.md) — the bundled
  configs and their fields.
- [Bundled agents](../bundled-agents.md) — the agents that ship out of the box.
