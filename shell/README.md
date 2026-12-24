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

## What the spike leaves open

- **Sign-in against a real provider.** The redirects, the 401, the CSRF check and the viewer of an
  OIDC login are tested with Spring Security's test support; no round trip with a provider has run.
- **Users and API tokens.** Nobody records who signed in, and `/api/**` takes no bearer token. The
  user store, the recorder and the token authentication are in `agents/management/mc-user*`,
  `mc-agent-host` and `agents/platform/spring/mc-agent-security`, and would have to move below the
  shell. `SecurityConfig` of the admin app and `ShellSecurityAutoConfiguration` are then one.
- **An expired session.** The renderer is answered 401 and does nothing with it yet.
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
