# shell — app shell (spike)

A frame that knows no application: sign-in, branding, layout, one live stream per browser tab and
seeding are the shell's, and an application — a CRM, an issue tracker, mindconnect's own chat and
admin screens — is a **module** that contributes to named slots. This is a spike: it proves the
cut with two demo applications and no agent module on the class path. It is not wired into the
root build, `mc-bom` or the admin UI.

## Modules

| Module | What it is |
|--------|------------|
| `mc-shell-api` | the contribution API: `ShellModule` and the records of its slots. A module depends on this only |
| `mc-shell` | the shell: `Shell` (facade), `ShellLayout` (the frame per request), `ShellStream` (the live stream), the HTML document |
| `mc-shell-starter` | Spring Boot starter: builds the shell from configuration and the class path, mounts it, seeds, and signs people in |
| `mc-shell-mindconnect-app` | mindconnect in the shell: chat, agents and LLM configs as its applications (not in the aggregator, see below) |
| `mc-shell-demo-crm` | contacts as a module: an application, its navigation, a status item, bundled contacts; names a contact as a subject |
| `mc-shell-demo-issues` | issues as a module: an application, a header badge, a stream source, and a panel and an action on any other module's subject |
| `mc-shell-demo-app` | Spring Boot host: a main class and `application.yaml`; everything else is the starter's |

## Slots

| Slot | `ShellModule` method | Where it shows |
|------|----------------------|----------------|
| App bar | `apps()` | header, one link per application |
| Navigation | `navigation(viewer)` | side menu, only the entries of the active application |
| Screens | `screens()` | content; the shell puts the frame around every page they answer |
| Header items | `headerItems(viewer)` | header, after the app bar |
| Status bar | `statusItems(viewer)` | footer |
| Subject | `subjectOf(path)` | says what a screen shows (`crm.contact` + id) |
| Subject actions | `subjectActions(subject, viewer)` | beside the screen that shows the subject, from any module |
| Side panels | `sidePanels(subject, viewer)` | beside the screen that shows the subject, from any module |
| Live stream | `streamSources()` | attached to the one stream of every open page |
| Initial data | `initialData()` | installed by `Shell.seed()` through `InitialDataInstaller` |

The subject is the seam between modules: the CRM says "this screen shows contact `ada`", the issue
module answers with the issues about it and a "New issue" action, and neither depends on the other.

![A contact of the CRM with the issue module's panel and action beside it](doc/spike-contact.png)

## Run

```bash
mvn -f shell/pom.xml install
mvn -f shell/mc-shell-demo-app/pom.xml spring-boot:run   # http://localhost:9095
```

Open a contact, create an issue from its side panel, and watch the badge in a second tab.

## Sign-in

Sign-in is the shell's, so no module brings its own. The starter has two modes, the same two the
admin UI has:

- `shell.auth.enabled=false` (default): nothing is asked for, everybody is `shell.auth.dev-user`.
- `shell.auth.enabled=true`: OpenID Connect with the one registration the host configures
  (`spring.security.oauth2.client.registration.<id>` and `.provider.<id>`). The flow runs on the
  server and the browser rides a session, so tokens never reach it. A navigation without a session
  goes to the provider, a fetch of the renderer gets 401, forms need the session's CSRF token, and
  "Sign out" in the header (`Shell.SIGN_OUT`) ends the session here and at the provider.

A screen takes the signed-in user as a `@UiValue ShellViewer` parameter.

An application brings no filter chain. What it needs on top it adds as a `ShellSecurityCustomizer`
bean (filters, headers, open addresses, for the browser chain and the API chain); a host whose REST
APIs take more than the shell's tokens replaces the `ShellApiAuthentication` bean. `shell.api.paths`
names the REST APIs, `/api/**` unless set.

## Users and API tokens

The shell records who signs in (`ShellUserService`) and issues personal API tokens
(`ShellApiTokenService`); its own screens, "My account" and "People" behind the user in the header,
are a module like any application's. Both services are ports: the starter keeps them in memory
unless the host has beans of its own. With sign-in on, `/api/**` takes a token as the person who
issued it (`GET /api/shell/viewer` says who that is).

## mindconnect in the shell

`mc-shell-mindconnect-app` is the admin application's runtime with the shell around it instead of
the admin layout: Chat, Agents and LLM configs sit in the app bar, the other admin screens are
reachable by their links. It needs the repository built first, so it is not in `shell/pom.xml`:

```bash
mvn install -DskipTests
MINDCONNECT_ENCRYPTION_SECRET_KEY=<32 chars> mvn -f shell/mc-shell-mindconnect-app/pom.xml spring-boot:run   # port 9096
```

How it hangs in, and what each seam showed:

- **Screens.** The chat is mounted by its own auto-configuration; `ChatHost.filtersAroundChatScreens`
  takes `Shell.frame()`. The admin's endpoints are bound with the same filter in place of
  `AdminUi.mountOn`, which hard-wires the admin layout. The admin's entry screen (`/`) stays out.
- **Document.** A module names the style sheets, the scripts and the installers its screens need.
  An installer is a browser module exporting `install(renderer, bus, main)`; the shell's start
  creates the renderer and the bus, awaits the installers, then asks for the first screen.
  mindconnect's is `js/mindconnect-installer.js`, which the admin application's `js/app.js` now
  calls as well: `app.js` is that application's start and nothing else.
- **People and tokens.** The two ports are backed by mindconnect's `UserService` and
  `ApiTokenService`, so "People" lists mindconnect's users and a token from "My account" is an
  `mct_` token.
- **Security.** The host has no filter chain of its own. `MindconnectShellSecurity`, a
  `ShellSecurityCustomizer`, adds to the shell's chains what `SecurityConfig` of the admin
  application adds to its own: the user recording, the namespace onboarding, CORS, frame options
  and the two open addresses. `ShellApiAuthentication` is mindconnect's `ApiAuthentication`, so
  `/api/**` and `/v1/**` take `mct_` tokens and the provider's access tokens. mindconnect reads the
  user from the security context, which the shell fills in both modes.
- **Navigation.** The app bar has Chat, Agents, LLM configs and Settings. The navigation beneath
  is the admin layout's own menu for the page (`AdminLayout.menuItems`), through two slots:
  `ShellModule.navigationItems` for a navigation a list of links cannot say (the chats folded
  under Chat, the groups AI, Tools, Data, Install, what extensions add) and `ShellModule.appOf`
  for the application a path belongs to. The menu's own links between its two faces stay out.
- **Header.** Live tasks, the notification bell and the namespace switch are the admin layout's
  own nodes (`AdminLayout.headerItems()`), contributed as header items; the user's stream they
  listen to is a page stream of the module (`ShellModule.pageStreams`). The style picker is a
  script that puts itself into any header, so it is one of the module's scripts, with the themes
  as its style sheets.
- **Model.** The scripted model is on the class path, so a chat answers without a provider's key:
  pick the config `scripted` in the chat and send `#script` / `answer Hello.`.

![mindconnect's chat in the shell](doc/spike-mindconnect-chat.png)

![The admin's header items in the shell, in the theme Amethyst](doc/spike-mindconnect-frame.png)

![The admin's menu as the shell's navigation](doc/spike-mindconnect-navigation.png)

## What the spike leaves open

- **Sign-in against a real provider.** The redirects, the 401, the CSRF check and the viewer of an
  OIDC login are tested with Spring Security's test support; no round trip with a provider has run.
- **The admin application's own security.** `SecurityConfig` of `mc-agent-admin-ui-app` is
  untouched and retires when that application runs in the shell; until then its request cache,
  CSRF handling, sign-out and entry points exist twice, and `ConfiguredUserFilter` repeats
  `DevUserFilter`. Not carried over: the `/login` page that signs in on a click, and the cookie
  that sends a turned-away user back to the provider. The onboarding guard lets `/admin/logout`
  through, not the shell's `/shell/sign-out`.
- **The lost-stream notice.** `js/lost-stream-notice.js` is installed by mindconnect, asks
  `/chat/streams` whether the server lives and puts its badge above the chat composer. A shell
  without mindconnect has no such notice; the generic half would be the shell's.
- **The admin's menu, borrowed.** The module asks the admin layout for a whole layout per slot and
  takes a part of it, three times a page (header, stream, menu), and without the request's UI
  session, so what the chat list remembers per session is not kept. `MindconnectShellConfig`
  repeats the assembly of `AdminUiConfig`.
- **Themes.** The theme is applied when the picker's script runs, not before first paint as the
  admin's document does, and `mindconnect.branding.theme` and `style-picker` are not passed on.
  Namespace and themes are mindconnect's here; a shell-wide workspace switch and theming would be
  slots of their own.
- **Stores.** Users and tokens of a host without stores of its own are gone with the process.
- **An expired session.** The shell's start loads the document again on a 401, which the host
  sends to sign-in; not tried against a session that really expired.
- **Namespaces and roles.** `ShellViewer` carries neither; contributions are not filtered.
- **Declared contributions.** Modules contribute in code. `ExtensionManifest` (`mc-extension-api`)
  already declares menu entries and routes per namespace; the two are to be one mechanism.
- **Host services for a module.** `ServiceLoader` builds a module without arguments, so the demo
  modules keep their data in memory. A real module needs the host's `PluginRegistry`.
- **Layout zones.** `UiAppShell` of mc-semantic-ui has header, menu, content and footer. The app
  bar is drawn into the header and the side panel into the content; a real activity bar, a bottom
  panel and a command palette need support in mc-semantic-ui.
- **Seeding per namespace** and the review of changed seeds (`NamespaceSeeding`,
  `InitialDataUpdateService`) stay in `agents/management`.
- **Stream across nodes.** Sources publish in the process.
- **mindconnect as a module.** The admin UI still builds its own frame (`AdminLayout`); moving its
  built-in menu into contributions is the first step towards hosting it here.
